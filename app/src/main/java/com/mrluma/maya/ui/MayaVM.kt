package com.mrluma.maya.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mrluma.maya.MayaApp
import com.mrluma.maya.data.*
import com.mrluma.maya.service.FloatingService
import com.mrluma.maya.tools.ActionEngine
import com.mrluma.maya.tools.Reminders
import com.mrluma.maya.voice.VoiceManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MayaVM(application: Application) : AndroidViewModel(application) {
    val a = application as MayaApp
    val dao = a.db.dao()
    val voice = a.voice
    val backend = a.backend
    val prefs = a.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, emptyPreferences())

    private fun <T> Flow<List<T>>.st() = stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val chats = dao.chats().st()
    val memories = dao.memories().st()
    val people = dao.people().st()
    val reminders = dao.reminders().st()
    val expenses = dao.expenses().st()
    val incoming = dao.incoming().st()
    val projects = dao.projects().st()
    val voiceMsgs = flow { emit(a.assistant.voiceChatId()) }.flatMapLatest { dao.msgs(it) }.st()

    val weather = MutableStateFlow<WeatherInfo?>(null)
    val weatherErr = MutableStateFlow<String?>(null)
    val lastReply = MutableStateFlow("")
    val streamingChatReply = MutableStateFlow("")
    val toast = MutableStateFlow<String?>(null)

    val geminiVerification = MutableStateFlow<AiClient.GeminiVerification?>(null)
    val verifyingModels = MutableStateFlow(false)
    val verifyError = MutableStateFlow<String?>(null)

    // ----- V2.5 Subscription, Trial, Auth, Admin Unlock & App Update State -----
    val isAdminUnlocked = MutableStateFlow(false)
    val appConfig = MutableStateFlow(backend.cachedAppConfig())
    val accessState = MutableStateFlow<AccessState>(AccessState.Unverified)
    val userAccount = MutableStateFlow<UserAccount?>(backend.cachedCurrentAccount())
    val trialRemainingSec = MutableStateFlow<Long?>(null)
    val checkingAccess = MutableStateFlow(false)

    val publishedUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val updateDismissed = MutableStateFlow(false)
    val updateDownloadProgress = MutableStateFlow<Float?>(null)
    val updateDownloading = MutableStateFlow(false)
    val updateError = MutableStateFlow<String?>(null)
    val downloadedApkFile = MutableStateFlow<File?>(null)
    val manualUpdateMessage = MutableStateFlow<String?>(null)

    val pendingAction = a.pendingAction
    val globalVoiceStatus = a.globalVoiceStatus
    val wakeListeningActive = a.wakeListeningActive
    val wakeMicLevel = a.wakeMicLevel
    val navRequests = a.navRequests

    private var activeVoiceJob: Job? = null
    private var activeChatJob: Job? = null
    private var activeDownloadJob: Job? = null

    init {
        viewModelScope.launch {
            backend.refreshCurrentAccount().onSuccess { fresh ->
                userAccount.value = fresh
            }
            refreshBootstrapState(startTrial = false)
        }
        // Server-offset authoritative 1-second trial/premium expiration ticker
        viewModelScope.launch {
            while (isActive) {
                when (val st = accessState.value) {
                    is AccessState.TrialActive -> {
                        if (st.trialStarted) {
                            val currentSec = trialRemainingSec.value ?: (st.remainingMs / 1000L)
                            if (currentSec <= 1L) {
                                trialRemainingSec.value = 0L
                                refreshAccessState(startTrial = false)
                            } else {
                                trialRemainingSec.value = currentSec - 1L
                            }
                        } else {
                            trialRemainingSec.value = st.durationMinutes * 60L
                        }
                    }
                    is AccessState.PremiumActive -> {
                        trialRemainingSec.value = null
                        if (backend.currentServerNowMs() >= st.expiresAtMs) {
                            refreshAccessState(startTrial = false)
                        }
                    }
                    else -> trialRemainingSec.value = null
                }
                delay(1000L)
            }
        }
    }

    fun set(k: String, v: String) { viewModelScope.launch { a.settings.put(k, v) } }
    fun setB(k: String, v: Boolean) = set(k, if (v) "1" else "0")

    private fun applyCloudVoiceConfig(cfg: AppConfig) {
        val p = prefs.value
        val elEnabled = p.gb("elevenlabs_enabled", true)
        val localVoiceId = p.g("elevenlabs_voice_id", "").trim()
        val effectiveVoiceId = localVoiceId.ifBlank {
            cfg.elevenLabsVoiceId.trim().ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID }
        }
        val effectiveVoiceName = cfg.elevenLabsVoiceName.trim().ifBlank {
            com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_NAME
        }
        voice.configureElevenLabs(
            enabled = elEnabled,
            voiceId = effectiveVoiceId,
            voiceName = effectiveVoiceName,
            remoteApiKey = cfg.elevenLabsApiKey
        )
        if (elEnabled && voice.hasElevenLabsKey()) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val resolved = com.mrluma.maya.voice.ElevenLabsTts.resolveApiKey(a.secure, cfg.elevenLabsApiKey)
                voice.elevenLabs.warmUp(resolved, effectiveVoiceId)
            }
        }
    }

    // ----- V2.5 Cloud Bootstrap, Access & Updates -----
    fun reloadAppConfig() {
        viewModelScope.launch {
            backend.fetchAppConfig(serverOnly = false).onSuccess { cfg ->
                appConfig.value = cfg
                applyCloudVoiceConfig(cfg)
            }
        }
    }

    suspend fun refreshBootstrapState(startTrial: Boolean = false) {
        backend.fetchAppConfig(serverOnly = false).onSuccess { cfg ->
            appConfig.value = cfg
            applyCloudVoiceConfig(cfg)
        }
        backend.checkLatestUpdate().onSuccess { upd ->
            publishedUpdate.value = upd
            if (upd != null && upd.mandatory) {
                updateDismissed.value = false
            }
        }
        refreshAccessState(startTrial = startTrial)
    }

    suspend fun refreshAccessState(startTrial: Boolean = false): AccessState {
        checkingAccess.value = true
        return try {
            val st = backend.verifyAccess(startTrialIfEligible = startTrial)
            accessState.value = st
            trialRemainingSec.value = when (st) {
                is AccessState.TrialActive -> if (st.trialStarted) st.remainingMs / 1000L else st.durationMinutes * 60L
                else -> null
            }
            st
        } finally {
            checkingAccess.value = false
        }
    }

    suspend fun ensureAiAccess(): Boolean {
        val current = accessState.value
        val updated = when (current) {
            is AccessState.PremiumActive -> {
                if (backend.currentServerNowMs() < current.expiresAtMs) current
                else refreshAccessState(startTrial = false)
            }
            is AccessState.TrialActive -> {
                if (!current.trialStarted) {
                    refreshAccessState(startTrial = true)
                } else {
                    val sec = trialRemainingSec.value ?: (current.remainingMs / 1000L)
                    if (sec > 0L) current else refreshAccessState(startTrial = false)
                }
            }
            else -> refreshAccessState(startTrial = true)
        }
        return when (updated) {
            is AccessState.PremiumActive -> true
            is AccessState.TrialActive -> (updated.remainingMs > 0L)
            is AccessState.Locked -> {
                voice.error.value = updated.reason
                lastReply.value = "⚠ ${updated.reason}"
                a.navRequests.tryEmit("subscription")
                false
            }
            AccessState.Unverified -> false
        }
    }

    fun unlockAdmin(password: String): Boolean {
        val ok = AuthSecurity.verifyAdminPassword(password)
        if (ok) isAdminUnlocked.value = true
        return ok
    }

    fun lockAdmin() {
        isAdminUnlocked.value = false
    }

    suspend fun signUpUser(username: String, email: String, password: String): Result<UserAccount> {
        val res = backend.signUpUser(username, email, password)
        res.onSuccess { acct ->
            userAccount.value = acct
            refreshAccessState(startTrial = false)
        }
        return res
    }

    suspend fun loginUser(identifier: String, password: String): Result<UserAccount> {
        val res = backend.loginUser(identifier, password)
        res.onSuccess { acct ->
            userAccount.value = acct
            refreshAccessState(startTrial = false)
        }
        return res
    }

    fun signOutUser() {
        backend.signOutUser()
        userAccount.value = null
        viewModelScope.launch { refreshAccessState(startTrial = false) }
    }

    suspend fun activateLicenceKey(rawKey: String): Result<UserAccount> {
        val res = backend.activateLicenceKey(rawKey)
        res.onSuccess { acct ->
            userAccount.value = acct
            refreshAccessState(startTrial = false)
        }
        return res
    }

    fun checkUpdatesManual() {
        manualUpdateMessage.value = "Checking for updates…"
        viewModelScope.launch {
            backend.checkLatestUpdate()
                .onSuccess { upd ->
                    publishedUpdate.value = upd
                    if (upd == null) {
                        val (_, verName) = backend.installedVersionInfo()
                        manualUpdateMessage.value = "You are on the latest version (V$verName)."
                    } else {
                        updateDismissed.value = false
                        manualUpdateMessage.value = "Update available: V${upd.versionName} (Build ${upd.versionCode})"
                    }
                }
                .onFailure { e ->
                    manualUpdateMessage.value = "Update check failed: ${e.message ?: "network error"}"
                }
        }
    }

    fun dismissOptionalUpdate() {
        if (publishedUpdate.value?.mandatory != true) {
            updateDismissed.value = true
        }
    }

    fun downloadAndVerifyUpdate(update: AppUpdateInfo) {
        if (updateDownloading.value) return
        activeDownloadJob?.cancel()
        updateDownloading.value = true
        updateDownloadProgress.value = 0f
        updateError.value = null
        downloadedApkFile.value = null
        activeDownloadJob = viewModelScope.launch {
            backend.downloadAndVerifyUpdateApk(update) { pct ->
                updateDownloadProgress.value = pct
            }.onSuccess { file ->
                downloadedApkFile.value = file
                updateDownloadProgress.value = 1f
            }.onFailure { e ->
                updateError.value = e.message ?: "Download verification failed."
            }
            updateDownloading.value = false
        }
    }

    // ----- weather -----
    fun refreshWeather() {
        val city = prefs.value.g("city", "")
        if (city.isBlank()) {
            weather.value = null
            weatherErr.value = null
            return
        }
        viewModelScope.launch {
            WeatherClient.fetch(a.ai, city)
                .onSuccess { weather.value = it; weatherErr.value = null }
                .onFailure { weatherErr.value = it.message }
        }
    }

    // ----- live Gemini model verification -----
    fun verifyGeminiModels(force: Boolean = false) {
        val key = a.secure.get("gemini")
        if (key.isBlank()) {
            geminiVerification.value = null
            verifyError.value = "Add a Gemini API key to verify available models."
            return
        }
        if (verifyingModels.value) return
        verifyingModels.value = true
        verifyError.value = null
        viewModelScope.launch {
            a.ai.verifyGeminiModels(key, forceRefresh = force)
                .onSuccess { v ->
                    geminiVerification.value = v
                    v.recommendedDefaultId?.let { rec ->
                        set("verified_default_gemini", rec)
                        if (v.requestedAvailable && prefs.value.g("model_gemini", "").isBlank()) {
                            set("model_gemini", rec)
                        }
                    }
                }
                .onFailure { e ->
                    verifyError.value = e.message
                }
            verifyingModels.value = false
        }
    }

    // ----- fast streaming voice loop (listen -> stream AI -> stream sentence TTS -> optionally listen again) -----
    fun toggleMic() {
        when (voice.state.value) {
            VoiceManager.St.SPEAKING -> {
                activeVoiceJob?.cancel()
                a.ai.cancelActiveStream()
                a.clearPostSpeechAction()
                voice.stopSpeaking()
            }
            VoiceManager.St.LISTENING -> voice.cancelListening()
            VoiceManager.St.THINKING -> {
                activeVoiceJob?.cancel()
                a.ai.cancelActiveStream()
                a.clearPostSpeechAction()
                voice.state.value = VoiceManager.St.IDLE
            }
            VoiceManager.St.IDLE -> startVoiceTurn()
        }
    }

    fun startVoiceTurn() {
        activeVoiceJob?.cancel()
        a.ai.cancelActiveStream()
        a.clearPostSpeechAction()
        viewModelScope.launch {
            if (!ensureAiAccess()) return@launch
            val lang = prefs.value.g("lang", "bn")
            voice.listen(lang) { text ->
                activeVoiceJob?.cancel()
                activeVoiceJob = viewModelScope.launch {
                    if (!ensureAiAccess()) {
                        voice.state.value = VoiceManager.St.IDLE
                        return@launch
                    }
                    a.clearPostSpeechAction()
                    val p = prefs.value
                    val autoSpeak = p.gb("auto_speak", true)
                    var firstSentence = true
                    lastReply.value = ""
                    val reply = a.assistant.respondStream(
                        chatId = a.assistant.voiceChatId(),
                        text = text,
                        voice = true,
                        onPartialText = { partial -> lastReply.value = partial },
                        onSentenceReady = { sentence ->
                            if (autoSpeak) {
                                speakSegment(sentence, flush = firstSentence)
                                firstSentence = false
                            }
                        }
                    )
                    lastReply.value = reply
                    if (reply.startsWith("⚠")) {
                        a.clearPostSpeechAction()
                        voice.state.value = VoiceManager.St.IDLE
                        voice.error.value = reply
                        return@launch
                    }
                    if (autoSpeak) {
                        voice.setAllSegmentsQueuedCallback {
                            val hadDeferred = a.hasPendingPostSpeechAction()
                            a.consumePostSpeechAction()
                            if (!hadDeferred && prefs.value.gb("continuous", false)) startVoiceTurn()
                        }
                    } else {
                        voice.state.value = VoiceManager.St.IDLE
                        val hadDeferred = a.hasPendingPostSpeechAction()
                        if (hadDeferred) {
                            delay(450L)
                            a.consumePostSpeechAction()
                        } else if (prefs.value.gb("continuous", false)) {
                            startVoiceTurn()
                        }
                    }
                }
            }
        }
    }

    fun speak(text: String, done: (() -> Unit)? = null) {
        val p = prefs.value
        voice.speak(text, p.g("lang", "bn"), p.gf("speed", 1f), p.gf("pitch", 1.1f), p.g("voice_name", ""), p.gf("voice_volume", 1f), done)
    }

    private fun speakSegment(text: String, flush: Boolean) {
        val p = prefs.value
        voice.speakSegment(text, p.g("lang", "bn"), p.gf("speed", 1f), p.gf("pitch", 1.1f), p.g("voice_name", ""), p.gf("voice_volume", 1f), flush)
    }

    // ----- action confirmations -----
    fun confirmPendingAction(speakReply: Boolean = true) {
        viewModelScope.launch {
            val res = ActionEngine.confirmPending(a)
            lastReply.value = res
            if (speakReply) speak(res)
        }
    }

    fun cancelPendingAction() {
        val res = ActionEngine.cancelPending(a)
        lastReply.value = res
    }

    // ----- global voice service control -----
    fun setGlobalVoiceEnabled(ctx: Context, enabled: Boolean): String? {
        if (enabled) {
            if (!hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) {
                return "Allow Microphone permission first."
            }
            setB("global_voice_on", true)
            ContextCompat.startForegroundService(ctx, Intent(ctx, FloatingService::class.java))
            return null
        } else {
            setB("global_voice_on", false)
            if (FloatingService.running) {
                ctx.startService(Intent(ctx, FloatingService::class.java).setAction(FloatingService.ACTION_STOP_LISTENING))
            }
            return null
        }
    }

    fun stopGlobalListeningNow(ctx: Context) {
        setB("global_voice_on", false)
        voice.stopSpeaking()
        voice.cancelListening()
        if (FloatingService.running) {
            ctx.startService(Intent(ctx, FloatingService::class.java).setAction(FloatingService.ACTION_STOP_LISTENING))
        }
    }

    // ----- chat (with live token streaming) -----
    suspend fun newChat(): Long = dao.insertChat(Chat(title = "New chat"))
    fun send(chatId: Long, text: String, image: String? = null, onDone: (String) -> Unit = {}) {
        activeChatJob?.cancel()
        a.ai.cancelActiveStream()
        a.clearPostSpeechAction()
        streamingChatReply.value = ""
        activeChatJob = viewModelScope.launch {
            if (!ensureAiAccess()) {
                val msg = (accessState.value as? AccessState.Locked)?.reason
                    ?: "Free trial expired or unverified. Upgrade to Premium."
                onDone("⚠ $msg")
                return@launch
            }
            val r = a.assistant.respondStream(
                chatId = chatId,
                text = text,
                voice = false,
                imageB64 = image,
                onPartialText = { partial -> streamingChatReply.value = partial }
            )
            streamingChatReply.value = ""
            onDone(r)
            if (a.hasPendingPostSpeechAction()) {
                delay(450L)
                a.consumePostSpeechAction()
            }
        }
    }

    // ----- reminders -----
    fun addReminder(r: Reminder) { viewModelScope.launch { val id = dao.addReminder(r); Reminders.schedule(a, r.copy(id = id)) } }
    fun saveReminder(r: Reminder) { viewModelScope.launch { dao.updateReminder(r); if (r.enabled) Reminders.schedule(a, r) else Reminders.cancel(a, r.id) } }
    fun deleteReminder(r: Reminder) { viewModelScope.launch { Reminders.cancel(a, r.id); dao.deleteReminder(r) } }

    override fun onCleared() {
        activeVoiceJob?.cancel()
        activeChatJob?.cancel()
        activeDownloadJob?.cancel()
        super.onCleared()
    }
}
