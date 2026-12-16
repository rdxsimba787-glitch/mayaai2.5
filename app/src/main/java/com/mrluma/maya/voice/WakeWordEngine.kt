package com.mrluma.maya.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.mrluma.maya.MayaApp
import com.mrluma.maya.data.g
import com.mrluma.maya.data.gb
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.math.sqrt

/**
 * Low-power local wake-word gate.
 * Uses lightweight PCM energy / adaptive noise-floor Voice Activity Detection (never saves audio to disk),
 * and invokes SpeechRecognizer only when real speech above the ambient noise floor is detected.
 */
class WakeWordEngine(
    private val app: MayaApp,
    private val onWakeCommand: (commandText: String?) -> Unit,
    private val onStatusChange: (status: String) -> Unit
) {
    private var job: Job? = null
    @Volatile
    private var paused = false
    @Volatile
    private var checkingPhrase = false

    fun isRunning(): Boolean = job?.isActive == true

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            app.wakeListeningActive.value = false
            onStatusChange("Microphone permission missing")
            return
        }
        paused = false
        checkingPhrase = false
        job = scope.launch(Dispatchers.Default) {
            runVadLoop()
        }
    }

    fun pauseForActiveSession() {
        paused = true
        app.wakeMicLevel.value = 0f
    }

    fun resumeAfterSession() {
        paused = false
        checkingPhrase = false
    }

    fun stop() {
        job?.cancel()
        job = null
        paused = false
        checkingPhrase = false
        app.wakeListeningActive.value = false
        app.wakeMicLevel.value = 0f
    }

    private suspend fun runVadLoop() {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        var recorder: AudioRecord? = null
        try {
            recorder = createRecorder(sampleRate, minBuf)
            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                app.wakeListeningActive.value = false
                onStatusChange("Microphone busy or blocked by Android")
                return
            }
            recorder.startRecording()
            app.wakeListeningActive.value = true
            val p0 = app.settings.flow.first()
            val wakePhrase = p0.g("wake_phrase", "Hey MAYA")
            onStatusChange("Listening for \"$wakePhrase\"")

            val buf = ShortArray(minBuf / 2)
            var noiseFloor = 450.0
            var hotFrames = 0

            while (currentCoroutineContext().isActive) {
                if (paused || checkingPhrase || app.voice.state.value != VoiceManager.St.IDLE) {
                    app.wakeMicLevel.value = 0f
                    delay(180)
                    continue
                }

                val rec = recorder
                if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                    delay(400)
                    continue
                }

                // If another app took exclusive audio focus or mic failed, back off gracefully
                val read = rec.read(buf, 0, buf.size)
                if (read <= 0) {
                    app.wakeListeningActive.value = false
                    onStatusChange("Microphone unavailable (another app may be using it)")
                    delay(1200)
                    continue
                }

                var sumSq = 0.0
                for (i in 0 until read) {
                    val s = buf[i].toDouble()
                    sumSq += s * s
                }
                val rms = sqrt(sumSq / read)
                val norm = ((rms - 150.0) / 3500.0).toFloat().coerceIn(0f, 1f)
                app.wakeMicLevel.value = norm

                // Adaptive background noise floor (tracks quiet room vs noisy environment)
                if (rms < noiseFloor * 1.4) {
                    noiseFloor = (noiseFloor * 0.94 + rms * 0.06).coerceIn(320.0, 2200.0)
                }
                val threshold = maxOf(noiseFloor * 2.35, 950.0)

                if (rms > threshold) {
                    hotFrames++
                    if (hotFrames >= 2) {
                        hotFrames = 0
                        checkingPhrase = true
                        app.wakeListeningActive.value = false
                        // Release AudioRecord before invoking SpeechRecognizer so mic is not locked
                        runCatching { rec.stop(); rec.release() }
                        recorder = null

                        checkSpokenWakePhrase()

                        // Wait until active session completes before re-acquiring AudioRecord
                        while (currentCoroutineContext().isActive && (paused || checkingPhrase || app.voice.state.value != VoiceManager.St.IDLE)) {
                            delay(200)
                        }
                        if (!currentCoroutineContext().isActive) break
                        val p = app.settings.flow.first()
                        if (!p.gb("global_voice_on", false) || !p.gb("wake_word_on", true)) break

                        recorder = createRecorder(sampleRate, minBuf)
                        if (recorder != null && recorder.state == AudioRecord.STATE_INITIALIZED) {
                            recorder.startRecording()
                            app.wakeListeningActive.value = true
                            onStatusChange("Listening for \"${p.g("wake_phrase", "Hey MAYA")}\"")
                        } else {
                            app.wakeListeningActive.value = false
                            onStatusChange("Microphone busy — tap floating mic to speak")
                            delay(1800)
                        }
                    }
                } else {
                    hotFrames = (hotFrames - 1).coerceAtLeast(0)
                }
                delay(40)
            }
        } catch (_: CancellationException) {
            // Normal shutdown
        } catch (e: SecurityException) {
            app.wakeListeningActive.value = false
            onStatusChange("Microphone permission denied")
        } catch (e: Exception) {
            app.wakeListeningActive.value = false
            onStatusChange("Wake detector paused: ${e.message}")
        } finally {
            app.wakeListeningActive.value = false
            app.wakeMicLevel.value = 0f
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
        }
    }

    private fun createRecorder(sampleRate: Int, minBuf: Int): AudioRecord? {
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull()
    }

    private suspend fun checkSpokenWakePhrase() {
        val p = app.settings.flow.first()
        val lang = p.g("lang", "bn")
        val target = p.g("wake_phrase", "Hey MAYA").trim().ifBlank { "Hey MAYA" }
        onStatusChange("Checking wake phrase…")

        val done = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            app.voice.listen(
                l = lang,
                offlinePreferred = false,
                onError = {
                    checkingPhrase = false
                    done.complete(Unit)
                },
                onFinal = { spoken ->
                    val trailing = extractCommandAfterWake(spoken, target)
                    if (trailing != null) {
                        paused = true
                        checkingPhrase = false
                        onWakeCommand(trailing.takeIf { it.isNotBlank() })
                    } else {
                        app.voice.state.value = VoiceManager.St.IDLE
                        checkingPhrase = false
                    }
                    done.complete(Unit)
                }
            )
        }
        withTimeoutOrNull(7500L) { done.await() }
        if (checkingPhrase) {
            withContext(Dispatchers.Main) { app.voice.cancelListening() }
            checkingPhrase = false
        }
    }

    companion object {
        private val BUILTIN_ALIASES = listOf(
            "hey maya", "he maya", "hi maya", "ei maya", "hay maya", "okay maya", "ok maya", "maya",
            "হেই মায়া", "এই মায়া", "হে মায়া", "হাই মায়া", "ও মায়া", "হ্যালো মায়া", "মায়া", "মায়া"
        )

        /**
         * Returns trailing command (or "" if only wake phrase was spoken),
         * or null if the spoken text did not match the wake phrase.
         */
        fun extractCommandAfterWake(spoken: String, configuredWake: String): String? {
            val clean = spoken.trim()
            if (clean.isBlank()) return null
            val low = clean.lowercase()
            val targets = (listOf(configuredWake.lowercase().trim()) + BUILTIN_ALIASES).distinct().filter { it.isNotBlank() }
            for (w in targets) {
                if (low == w) return ""
                if (low.startsWith("$w ")) return clean.substring(w.length).trim().trimStart(',', ':', ' ')
                if (low.startsWith("$w,")) return clean.substring(w.length + 1).trim()
                val idx = low.indexOf(w)
                if (idx in 0..16) return clean.substring(idx + w.length).trim().trimStart(',', ':', ' ')
            }
            return null
        }
    }
}
