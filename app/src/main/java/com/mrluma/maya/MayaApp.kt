package com.mrluma.maya

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.mrluma.maya.data.*
import com.mrluma.maya.tools.PendingAction
import com.mrluma.maya.voice.VoiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MayaApp : Application() {
    lateinit var db: MayaDb
    lateinit var settings: Settings
    lateinit var secure: SecureStore
    lateinit var ai: AiClient
    lateinit var voice: VoiceManager
    lateinit var assistant: Assistant
    lateinit var backend: BackendRepository
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Latest screen capture (set by ScreenCaptureService after the user consented). */
    val scanBitmap = MutableStateFlow<Bitmap?>(null)
    val scanBusy = MutableStateFlow(false)

    /** Real Global Voice service & wake-word state (never faked). */
    val globalVoiceStatus = MutableStateFlow("Stopped")
    val wakeListeningActive = MutableStateFlow(false)
    val wakeMicLevel = MutableStateFlow(0f)

    /** Pending sensitive action awaiting explicit user confirmation (Call, Message, Accessibility Click). */
    val pendingAction = MutableStateFlow<PendingAction?>(null)

    /** Conversational App Builder state ("আমাকে একটি অ্যাপ বানিয়ে দাও" -> awaiting user's app description). */
    val awaitingAppDescription = MutableStateFlow(false)
    val lastGeneratedAppFolder = MutableStateFlow("")

    /** Navigation requests triggered by voice/action engine. */
    val navRequests = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Deferred UI/app-launch action executed immediately AFTER MAYA finishes speaking. */
    @Volatile
    private var pendingPostSpeechAction: (() -> Unit)? = null

    fun scheduleAfterSpeech(action: () -> Unit) {
        pendingPostSpeechAction = action
    }

    fun hasPendingPostSpeechAction(): Boolean = pendingPostSpeechAction != null

    fun clearPostSpeechAction() {
        pendingPostSpeechAction = null
    }

    fun consumePostSpeechAction() {
        val act = pendingPostSpeechAction ?: return
        pendingPostSpeechAction = null
        Handler(Looper.getMainLooper()).post {
            runCatching { act() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = MayaDb.build(this)
        settings = Settings(this)
        secure = SecureStore(this)
        backend = BackendRepository(this, secure)
        ai = AiClient()
        voice = VoiceManager(this)
        assistant = Assistant(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("maya_bg", "Global Voice & Floating Assistant", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("maya_reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel("maya_scan", "Screen scan", NotificationManager.IMPORTANCE_LOW))

        scope.launch(Dispatchers.IO) {
            runCatching {
                val p = settings.flow.first()
                val provider = p.g("provider", "gemini")
                ai.warmUp(provider, secure.get(provider))
                val cachedCfg = backend.cachedAppConfig()
                val elEnabled = p.gb("elevenlabs_enabled", true)
                val localVid = p.g("elevenlabs_voice_id", "").trim()
                val elVoiceId = localVid.ifBlank {
                    cachedCfg.elevenLabsVoiceId.ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID }
                }
                val elVoiceName = cachedCfg.elevenLabsVoiceName.ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_NAME }
                voice.configureElevenLabs(elEnabled, elVoiceId, elVoiceName, cachedCfg.elevenLabsApiKey)
                val elKey = com.mrluma.maya.voice.ElevenLabsTts.resolveApiKey(secure, cachedCfg.elevenLabsApiKey)
                if (elEnabled && elKey.isNotBlank()) voice.elevenLabs.warmUp(elKey, elVoiceId)
            }
        }
    }
}

val Context.app: MayaApp get() = applicationContext as MayaApp
