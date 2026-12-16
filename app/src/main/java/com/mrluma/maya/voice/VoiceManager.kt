package com.mrluma.maya.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.mrluma.maya.MayaApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Repaired Android SpeechRecognizer (STT) + ElevenLabs Female Voice ("Shirin - Bold and Assured")
 * with automatic fallback to Android's best female TextToSpeech (TTS).
 * Supports sentence-by-sentence streaming playback, audio focus management, and instant barge-in.
 */
class VoiceManager(private val ctx: Context) : TextToSpeech.OnInitListener {
    enum class St { IDLE, LISTENING, THINKING, SPEAKING }

    private data class SpeechItem(
        val id: String,
        val text: String,
        val lang: String,
        val rate: Float,
        val pitch: Float,
        val voiceName: String?,
        val volume: Float
    )

    val state = MutableStateFlow(St.IDLE)
    val partial = MutableStateFlow("")
    val level = MutableStateFlow(0f)
    val error = MutableStateFlow<String?>(null)
    val ttsReadyFlow = MutableStateFlow(false)
    val activeEnginePkg = MutableStateFlow("")
    val activeVoiceLabel = MutableStateFlow("Checking voices…")
    val useElevenLabsFlow = MutableStateFlow(true)
    val elevenLabsVoiceIdFlow = MutableStateFlow(ElevenLabsTts.DEFAULT_VOICE_ID)
    val elevenLabsVoiceNameFlow = MutableStateFlow(ElevenLabsTts.DEFAULT_VOICE_NAME)

    val elevenLabs = ElevenLabsTts()
    @Volatile
    private var remoteElevenApiKey: String = ""

    private val main = Handler(Looper.getMainLooper())
    private val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = runCatching { TextToSpeech(ctx, this) }.getOrNull()
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focus: AudioFocusRequest? = null
    private var retries = 0
    private var cb: ((String) -> Unit)? = null
    private var errCb: ((String) -> Unit)? = null
    private var lang = "bn"
    private var preferOffline = false
    private var doneCb: (() -> Unit)? = null
    private val pendingUtterances = LinkedHashSet<String>()
    private val elevenQueue = ArrayDeque<SpeechItem>()
    private var elevenPlayerJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var listenToken = 0L
    private var speechStarted = false

    companion object {
        fun locale(l: String): Locale = when (l) {
            "bn", "bn-en" -> Locale("bn", "BD")
            "hi" -> Locale("hi", "IN")
            else -> Locale.US
        }

        fun sttTag(l: String): String = when (l) {
            "bn" -> "bn-BD"
            "bn-en" -> "bn-BD"
            "hi" -> "hi-IN"
            else -> "en-US"
        }

        fun looksFemale(name: String): Boolean {
            val n = name.lowercase()
            if (n.contains("male") && !n.contains("female")) return false
            if (n.contains("female") || Regex("(-|#)(f|female)(\\b|-|_|\\d)").containsMatchIn(n)) return true
            // Known Google TTS female neural/local voice identifiers for en / bn / hi
            return listOf(
                "sfg", "iob", "tpf", "tpc", "gba", "gbc", "ena", "enc", "ban", "hia", "hic",
                "wavenet-a", "wavenet-c", "wavenet-e", "wavenet-f", "neural2-c", "neural2-e", "neural2-f"
            ).any { n.contains(it) }
        }

        fun looksMale(name: String): Boolean {
            val n = name.lowercase()
            if (n.contains("female")) return false
            if (n.contains("male") || Regex("(-|#)(m|male)(\\b|-|_|\\d)").containsMatchIn(n)) return true
            return listOf("iom", "tpd", "iol", "gbb", "end", "hid", "bap", "wavenet-b", "wavenet-d", "neural2-d").any { n.contains(it) }
        }

        fun cleanForSpeech(s: String): String = s
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[*#`_>~|]"), " ")
            .replace(Regex("https?://\\S+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun resolveElevenKey(): String {
        val secure = runCatching { (ctx.applicationContext as? MayaApp)?.secure }.getOrNull()
        return ElevenLabsTts.resolveApiKey(secure, remoteElevenApiKey)
    }

    fun hasElevenLabsKey(): Boolean = resolveElevenKey().isNotBlank()

    fun elevenKeySource(): String {
        val secure = runCatching { (ctx.applicationContext as? MayaApp)?.secure }.getOrNull()
        if (!secure?.get("elevenlabs")?.trim().isNullOrBlank()) return "Local API Key"
        if (remoteElevenApiKey.isNotBlank()) return "Admin Cloud Config"
        val buildKey = runCatching { com.mrluma.maya.BuildConfig.ELEVENLABS_API_KEY.trim() }.getOrDefault("")
        if (buildKey.isNotBlank() && buildKey != "ELEVENLABS_API_KEY_DEFAULT_VALUE") return "Build Secrets"
        return "Not configured"
    }

    fun configureElevenLabs(
        enabled: Boolean,
        voiceId: String,
        voiceName: String = elevenLabsVoiceNameFlow.value,
        remoteApiKey: String? = null
    ) {
        useElevenLabsFlow.value = enabled
        elevenLabsVoiceIdFlow.value = voiceId.trim().ifBlank { ElevenLabsTts.DEFAULT_VOICE_ID }
        elevenLabsVoiceNameFlow.value = voiceName.trim().ifBlank { ElevenLabsTts.DEFAULT_VOICE_NAME }
        if (remoteApiKey != null) {
            remoteElevenApiKey = remoteApiKey.trim()
        }
        refreshActiveVoiceLabel(lang, "")
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        ttsReadyFlow.value = ttsReady
        if (!ttsReady) {
            if (!hasElevenLabsKey()) {
                error.value = "Text-to-speech engine failed to start"
                activeVoiceLabel.value = "TTS unavailable"
            } else {
                refreshActiveVoiceLabel(lang, "")
            }
            return
        }
        activeEnginePkg.value = tts?.defaultEngine.orEmpty()
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { main.post { finishUtterance(id) } }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { main.post { finishUtterance(id) } }
            override fun onError(id: String?, errorCode: Int) { main.post { finishUtterance(id) } }
        })
        refreshActiveVoiceLabel(lang, "")
    }

    fun availableEngines(): List<TextToSpeech.EngineInfo> = runCatching { tts?.engines ?: emptyList() }.getOrDefault(emptyList())

    fun setEngine(enginePkg: String) {
        if (enginePkg.isBlank() || enginePkg == activeEnginePkg.value) return
        main.post {
            tts?.stop()
            tts?.shutdown()
            ttsReady = false
            ttsReadyFlow.value = false
            tts = TextToSpeech(ctx, this, enginePkg)
            activeEnginePkg.value = enginePkg
        }
    }

    private fun requestFocus() {
        abandonFocus()
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { c ->
                if (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    main.post { stopSpeaking() }
                }
            }
            .build()
        focus = r
        am.requestAudioFocus(r)
    }

    private fun abandonFocus() {
        focus?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        focus = null
    }

    fun playReadyTone() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 110)
            main.postDelayed({ runCatching { tg.release() } }, 200)
        }
    }

    // ---------- TTS ----------
    fun voices(l: String): List<Voice> {
        val targetLang = locale(l).language
        return runCatching {
            tts?.voices
                ?.filter { it.locale?.language == targetLang }
                ?.sortedWith(compareByDescending<Voice> { looksFemale(it.name) }.thenBy { it.isNetworkConnectionRequired }.thenBy { it.name })
        }.getOrNull() ?: emptyList()
    }

    fun femaleVoices(l: String): List<Voice> = voices(l).filter { looksFemale(it.name) }

    fun pickBestFemaleVoice(l: String): Voice? {
        val list = voices(l)
        return list.firstOrNull { looksFemale(it.name) && !it.isNetworkConnectionRequired }
            ?: list.firstOrNull { looksFemale(it.name) }
            ?: list.firstOrNull { !looksMale(it.name) && !it.isNetworkConnectionRequired }
            ?: list.firstOrNull { !looksMale(it.name) }
            ?: list.firstOrNull()
    }

    fun refreshActiveVoiceLabel(l: String, voiceName: String) {
        if (useElevenLabsFlow.value && hasElevenLabsKey()) {
            val vid = elevenLabsVoiceIdFlow.value
            val vName = elevenLabsVoiceNameFlow.value.ifBlank { ElevenLabsTts.DEFAULT_VOICE_NAME }
            val label = if (vid == ElevenLabsTts.DEFAULT_VOICE_ID) {
                "$vName (ElevenLabs Female)"
            } else {
                "$vName ($vid)"
            }
            activeVoiceLabel.value = label
            return
        }
        val v = runCatching {
            if (voiceName.isNotBlank()) tts?.voices?.firstOrNull { it.name == voiceName } else pickBestFemaleVoice(l)
        }.getOrNull()
        activeVoiceLabel.value = when {
            useElevenLabsFlow.value && !hasElevenLabsKey() ->
                "${elevenLabsVoiceNameFlow.value} (Set ElevenLabs API key in Admin or Settings; using Android Female)"
            !ttsReady -> "Initializing TTS…"
            v == null -> "System female default (${locale(l).displayLanguage})"
            looksFemale(v.name) -> "${v.name} (Female)"
            else -> "${v.name} (Female tuned)"
        }
    }

    fun speak(
        text: String,
        lang: String,
        rate: Float,
        pitch: Float,
        voiceName: String?,
        volume: Float = 1f,
        onDone: (() -> Unit)? = null
    ) {
        speakSegment(text, lang, rate, pitch, voiceName, volume, flush = true, onAllDone = onDone)
    }

    /**
     * Streaming TTS: plays via ElevenLabs ("Shirin - Bold and Assured") when configured,
     * with seamless automatic fallback to Android female TTS if key/network is unavailable.
     */
    fun speakSegment(
        text: String,
        lang: String,
        rate: Float,
        pitch: Float,
        voiceName: String?,
        volume: Float = 1f,
        flush: Boolean = false,
        onAllDone: (() -> Unit)? = null
    ) {
        main.post {
            val clean = cleanForSpeech(text).take(minOf(3800, TextToSpeech.getMaxSpeechInputLength() - 1))
            if (clean.isBlank()) {
                if (flush || (pendingUtterances.isEmpty() && elevenQueue.isEmpty() && elevenPlayerJob?.isActive != true)) {
                    onAllDone?.invoke()
                }
                return@post
            }

            if (flush) {
                cancelPlaybackInternal()
            }
            if (onAllDone != null) {
                doneCb = onAllDone
            }

            val elevenKey = resolveElevenKey()
            if (useElevenLabsFlow.value && elevenKey.isNotBlank()) {
                val id = "el_${System.nanoTime()}"
                elevenQueue.addLast(SpeechItem(id, clean, lang, rate, pitch, voiceName, volume))
                if (state.value != St.SPEAKING) {
                    requestFocus()
                    state.value = St.SPEAKING
                }
                val vName = elevenLabsVoiceNameFlow.value.ifBlank { ElevenLabsTts.DEFAULT_VOICE_NAME }
                activeVoiceLabel.value = if (elevenLabsVoiceIdFlow.value == ElevenLabsTts.DEFAULT_VOICE_ID) {
                    "$vName (ElevenLabs Female)"
                } else {
                    "$vName (${elevenLabsVoiceIdFlow.value})"
                }
                ensureElevenPlayerRunning(elevenKey)
                return@post
            }

            speakViaAndroidTts(clean, lang, rate, pitch, voiceName, volume, flush)
        }
    }

    private fun ensureElevenPlayerRunning(initialKey: String) {
        if (elevenPlayerJob?.isActive == true) return
        elevenPlayerJob = voiceScope.launch {
            try {
                while (elevenQueue.isNotEmpty()) {
                    val item = elevenQueue.removeFirst()
                    val apiKey = resolveElevenKey().ifBlank { initialKey }
                    val voiceId = elevenLabsVoiceIdFlow.value.ifBlank { ElevenLabsTts.DEFAULT_VOICE_ID }
                    val synth = elevenLabs.synthesizeToTempFile(
                        apiKey = apiKey,
                        voiceId = voiceId,
                        text = item.text,
                        speed = item.rate,
                        cacheDir = File(ctx.cacheDir, "eleven_tts")
                    )
                    val mp3 = synth.getOrNull()
                    if (mp3 != null) {
                        val played = playMp3Suspending(mp3, item.volume)
                        runCatching { mp3.delete() }
                        if (!played) {
                            speakViaAndroidTtsSyncFallback(item)
                        }
                    } else {
                        // Seamless female fallback on network/quota failure
                        activeVoiceLabel.value = "Android Female Fallback (${synth.exceptionOrNull()?.message?.take(36) ?: "offline"})"
                        speakViaAndroidTtsSyncFallback(item)
                    }
                }
                if (pendingUtterances.isEmpty()) {
                    finishAllSpeech()
                }
            } finally {
                elevenPlayerJob = null
            }
        }
    }

    private suspend fun playMp3Suspending(file: File, volume: Float): Boolean =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val mp = MediaPlayer()
                mediaPlayer = mp
                val finish: (Boolean) -> Unit = { ok ->
                    if (mediaPlayer === mp) mediaPlayer = null
                    runCatching { mp.release() }
                    if (cont.isActive) cont.resume(ok)
                }
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                val v = volume.coerceIn(0.05f, 1.0f)
                mp.setVolume(v, v)
                mp.setOnCompletionListener { finish(true) }
                mp.setOnErrorListener { _, _, _ -> finish(false); true }
                cont.invokeOnCancellation {
                    if (mediaPlayer === mp) mediaPlayer = null
                    runCatching { mp.stop() }
                    runCatching { mp.release() }
                }
                runCatching {
                    mp.setDataSource(file.absolutePath)
                    mp.prepareAsync()
                    mp.setOnPreparedListener { player ->
                        if (cont.isActive) player.start()
                    }
                }.onFailure {
                    finish(false)
                }
            }
        }

    private fun speakViaAndroidTtsSyncFallback(item: SpeechItem) {
        speakViaAndroidTts(
            clean = item.text,
            lang = item.lang,
            rate = item.rate,
            pitch = item.pitch,
            voiceName = item.voiceName,
            volume = item.volume,
            flush = false
        )
    }

    private fun speakViaAndroidTts(
        clean: String,
        lang: String,
        rate: Float,
        pitch: Float,
        voiceName: String?,
        volume: Float,
        flush: Boolean
    ) {
        val t = tts
        if (t == null || !ttsReady) {
            error.value = "Text-to-speech is not ready yet"
            if (elevenQueue.isEmpty() && elevenPlayerJob?.isActive != true) {
                finishAllSpeech()
            }
            return
        }

        val loc = locale(lang)
        val langRes = t.setLanguage(loc)
        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
            error.value = "Voice data for ${loc.displayLanguage} is not installed on this TTS engine."
        }

        val chosen = runCatching {
            if (!voiceName.isNullOrBlank()) {
                t.voices?.firstOrNull { it.name == voiceName } ?: pickBestFemaleVoice(lang)
            } else {
                pickBestFemaleVoice(lang)
            }
        }.getOrNull()
        chosen?.let {
            runCatching { t.voice = it }
            activeVoiceLabel.value = if (looksFemale(it.name)) "${it.name} (Female)" else "${it.name} (Female tuned)"
        }

        t.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        // Ensure a feminine pitch when an Android engine falls back to an unlabelled voice
        val effectivePitch = when {
            chosen != null && looksFemale(chosen.name) -> pitch
            chosen != null && looksMale(chosen.name) -> (pitch * 1.24f).coerceIn(1.15f, 1.55f)
            else -> (pitch * 1.12f).coerceIn(1.08f, 1.55f)
        }
        t.setPitch(effectivePitch.coerceIn(0.5f, 2.0f))

        if (state.value != St.SPEAKING) {
            requestFocus()
            state.value = St.SPEAKING
        }

        val id = "maya_${System.nanoTime()}"
        pendingUtterances.add(id)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.05f, 1.0f))
        }
        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val status = t.speak(clean, queueMode, params, id)
        if (status == TextToSpeech.ERROR) {
            pendingUtterances.remove(id)
            if (pendingUtterances.isEmpty() && elevenQueue.isEmpty() && elevenPlayerJob?.isActive != true) {
                finishAllSpeech()
            }
        }
    }

    fun setAllSegmentsQueuedCallback(onAllDone: () -> Unit) {
        main.post {
            if (pendingUtterances.isEmpty() && elevenQueue.isEmpty() && elevenPlayerJob?.isActive != true && state.value != St.SPEAKING) {
                onAllDone()
            } else {
                doneCb = onAllDone
            }
        }
    }

    private fun finishUtterance(id: String?) {
        if (id != null) pendingUtterances.remove(id)
        if (pendingUtterances.isEmpty() && elevenQueue.isEmpty() && elevenPlayerJob?.isActive != true) {
            finishAllSpeech()
        }
    }

    private fun finishAllSpeech() {
        if (state.value == St.SPEAKING) state.value = St.IDLE
        abandonFocus()
        val d = doneCb
        doneCb = null
        d?.invoke()
    }

    private fun cancelPlaybackInternal() {
        pendingUtterances.clear()
        elevenQueue.clear()
        elevenLabs.cancelActive()
        elevenPlayerJob?.cancel()
        elevenPlayerJob = null
        mediaPlayer?.let { mp ->
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
        tts?.stop()
    }

    /** Voice interruption: stops speech immediately and clears queued streaming segments. */
    fun stopSpeaking() {
        main.post {
            doneCb = null
            cancelPlaybackInternal()
            if (state.value == St.SPEAKING) state.value = St.IDLE
            abandonFocus()
        }
    }

    // ---------- STT ----------
    fun listen(
        l: String,
        offlinePreferred: Boolean = false,
        onError: ((String) -> Unit)? = null,
        onFinal: (String) -> Unit
    ) {
        main.post {
            if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
                val msg = "No speech recognition service available (enable Google Speech Services)."
                error.value = msg
                onError?.invoke(msg)
                return@post
            }
            stopSpeaking()
            val token = ++listenToken
            cb = onFinal
            errCb = onError
            lang = l
            preferOffline = offlinePreferred
            retries = 0
            error.value = null
            partial.value = ""
            state.value = St.LISTENING
            // Destroy previous recognizer cleanly and wait 90ms to avoid ERROR_RECOGNIZER_BUSY collisions
            runCatching { recognizer?.cancel(); recognizer?.destroy() }
            recognizer = null
            main.postDelayed({
                if (token == listenToken && cb != null) startRec(token)
            }, 90)
        }
    }

    private fun startRec(token: Long) {
        if (token != listenToken || cb == null) return
        speechStarted = false
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(listener)
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttTag(lang))
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, sttTag(lang))
            if (lang == "bn-en") {
                putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-US", "en-IN", "bn-BD"))
            } else if (lang == "bn") {
                putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-US"))
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 600L)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        requestFocus()
        partial.value = ""
        state.value = St.LISTENING
        runCatching { r.startListening(i) }.onFailure {
            fail("Could not start microphone: ${it.message}")
        }
    }

    fun cancelListening() {
        main.post {
            listenToken++
            cb = null
            errCb = null
            runCatching { recognizer?.cancel(); recognizer?.destroy() }
            recognizer = null
            abandonFocus()
            if (state.value == St.LISTENING) state.value = St.IDLE
            level.value = 0f
            partial.value = ""
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) {
            if (cb != null) state.value = St.LISTENING
        }

        override fun onBeginningOfSpeech() {
            speechStarted = true
        }

        override fun onRmsChanged(rms: Float) {
            level.value = ((rms + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(b: ByteArray?) {}

        override fun onEndOfSpeech() {
            level.value = 0f
        }

        override fun onPartialResults(b: Bundle?) {
            val p = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (p.isNotBlank()) partial.value = p
        }

        override fun onEvent(t: Int, b: Bundle?) {}

        override fun onResults(b: Bundle?) {
            abandonFocus()
            level.value = 0f
            val candidates = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val text = candidates.firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { partial.value }
            val c = cb
            cb = null
            errCb = null
            if (text.isBlank() || c == null) {
                state.value = St.IDLE
                return
            }
            state.value = St.THINKING
            c(text.trim())
        }

        override fun onError(code: Int) {
            level.value = 0f
            val token = listenToken
            when (code) {
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> {
                    if (retries < 2 && cb != null) {
                        retries++
                        error.value = "Network hiccup, retrying ($retries/2)…"
                        main.postDelayed({ startRec(token) }, 900)
                    } else {
                        fail("Speech recognition needs internet. Check your connection and tap the mic again.")
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    if (retries < 2 && cb != null) {
                        retries++
                        runCatching { recognizer?.cancel(); recognizer?.destroy() }
                        recognizer = null
                        main.postDelayed({ startRec(token) }, 350)
                    } else {
                        fail("Microphone is busy with another app. Try again.")
                    }
                }
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    val fallbackPartial = partial.value.trim()
                    val c = cb
                    if (fallbackPartial.isNotBlank() && c != null) {
                        cb = null; errCb = null
                        abandonFocus()
                        state.value = St.THINKING
                        c(fallbackPartial)
                    } else {
                        fail("I didn't catch that. Tap the mic and speak clearly.")
                    }
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail("Microphone permission is required.")
                SpeechRecognizer.ERROR_AUDIO -> fail("Audio input unavailable (another app may be using the mic).")
                else -> fail("Speech recognition error ($code).")
            }
        }
    }

    private fun fail(m: String) {
        error.value = m
        val ec = errCb
        cb = null
        errCb = null
        abandonFocus()
        if (state.value == St.LISTENING) state.value = St.IDLE
        ec?.invoke(m)
    }

    fun shutdown() {
        main.post {
            listenToken++
            cancelPlaybackInternal()
            voiceScope.cancel()
            runCatching { recognizer?.destroy() }
            recognizer = null
            tts?.stop()
            tts?.shutdown()
        }
    }
}
