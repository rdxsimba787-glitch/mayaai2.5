package com.mrluma.maya.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import com.mrluma.maya.MainActivity
import com.mrluma.maya.R
import com.mrluma.maya.app
import com.mrluma.maya.data.*
import com.mrluma.maya.tools.ActionEngine
import com.mrluma.maya.voice.VoiceManager
import com.mrluma.maya.voice.WakeWordEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/**
 * Foreground Microphone + Overlay Assistant Service.
 * Supports Global Voice Mode ("Hey MAYA" wake word + command execution over any app),
 * Floating Bubble + Confirmation HUD, and Edge Glow.
 * Displays a persistent notification with Stop Listening action and never hides mic activity.
 */
class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var bubble: ImageView? = null
    private var panel: LinearLayout? = null
    private var status: TextView? = null
    private var confirmBox: LinearLayout? = null
    private var glow: GlowView? = null
    private var bx = 100
    private var by = 300
    private var last: Preferences? = null
    private var wakeEngine: WakeWordEngine? = null
    private var activeVoiceJob: Job? = null
    private var lastNotificationStatus = ""
    private var serviceStartMs = System.currentTimeMillis()
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private val binder = LocalBinder()

    inner class LocalBinder : Binder() {
        fun getService(): FloatingService = this@FloatingService
    }

    companion object {
        const val ACTION_STOP_SERVICE = "STOP"
        const val ACTION_STOP_LISTENING = "STOP_LISTENING"
        const val ACTION_SPEAK_NOW = "SPEAK_NOW"
        private const val WAKELOCK_TIMEOUT_MS = 10 * 60_000L
        @Volatile var running = false
    }

    override fun onBind(i: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopListeningAndWake()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP_LISTENING -> {
                stopListeningAndWake()
                scope.launch {
                    app.settings.put("global_voice_on", "0")
                }
                if (last?.gb("float_on", false) != true && last?.gb("glow_on", false) != true) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                updateNotification("Listening stopped")
                return START_STICKY
            }
            ACTION_SPEAK_NOW -> {
                startFg("Activating microphone…")
                running = true
                ensureCollectorsStarted()
                triggerGlobalVoiceTurn(null)
                return START_STICKY
            }
        }
        startFg("Initializing…")
        running = true
        acquireWakeLock()
        ensureCollectorsStarted()
        return START_STICKY
    }

    private fun acquireWakeLock(timeoutMs: Long = WAKELOCK_TIMEOUT_MS) {
        runCatching {
            if (cpuWakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                cpuWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MayaAI:AssistantWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            cpuWakeLock?.let { wl ->
                if (!wl.isHeld) wl.acquire(timeoutMs) else wl.acquire(timeoutMs)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            cpuWakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        }
    }

    private fun ensureCollectorsStarted() {
        if (wakeEngine == null) {
            wakeEngine = WakeWordEngine(
                app = app,
                onWakeCommand = { trailing ->
                    scope.launch {
                        if (trailing.isNullOrBlank()) {
                            app.voice.playReadyTone()
                            triggerGlobalVoiceTurn(null)
                        } else {
                            triggerGlobalVoiceTurn(trailing)
                        }
                    }
                },
                onStatusChange = { st ->
                    app.globalVoiceStatus.value = st
                    updateNotification(st)
                }
            )
            begin()
        }
    }

    private fun activeModuleCount(): Int {
        val p = last
        var count = 0
        if (p?.gb("global_voice_on", false) == true || wakeEngine?.isRunning() == true) count++
        if (p?.gb("float_on", false) == true || bubble != null) count++
        if (p?.gb("glow_on", false) == true) count++
        if (MayaAccessibilityService.instance != null) count++
        if (NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)) count++
        return count.coerceAtLeast(1)
    }

    private fun buildNotification(statusText: String): Notification {
        val speakNow = PendingIntent.getService(
            this, 11,
            Intent(this, FloatingService::class.java).setAction(ACTION_SPEAK_NOW),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopAll = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val modules = activeModuleCount()
        val bodyText = "Running. $modules background module(s) active."
        return NotificationCompat.Builder(this, "maya_bg")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("MAYA background service")
            .setContentText(bodyText)
            .setSubText(statusText.take(44))
            .setWhen(serviceStartMs)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "STOP", stopAll)
            .addAction(0, "SPEAK", speakNow)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val modules = activeModuleCount()
        val key = "$modules|$statusText"
        if (!running || key == lastNotificationStatus) return
        lastNotificationStatus = key
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(4200, buildNotification(statusText))
    }

    private fun startFg(statusText: String) {
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val type = when {
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            Build.VERSION.SDK_INT >= 30 && mic -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else -> 0
        }
        try {
            ServiceCompat.startForeground(this, 4200, buildNotification(statusText), type)
        } catch (e: Exception) {
            app.globalVoiceStatus.value = "Android blocked foreground start: ${e.message}"
            stopSelf()
        }
    }

    private fun stopListeningAndWake() {
        activeVoiceJob?.cancel()
        app.ai.cancelActiveStream()
        wakeEngine?.stop()
        app.voice.cancelListening()
        app.voice.stopSpeaking()
        releaseWakeLock()
        app.wakeListeningActive.value = false
        app.globalVoiceStatus.value = "Stopped"
    }

    private fun begin() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val a = app

        scope.launch {
            a.settings.flow.collectLatest { p ->
                last = p
                val canOverlay = Settings.canDrawOverlays(this@FloatingService)
                if (canOverlay) applyBubble(p)

                val globalOn = p.gb("global_voice_on", false)
                val wakeOn = p.gb("wake_word_on", true)
                val hasMic = ContextCompat.checkSelfPermission(this@FloatingService, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

                if (globalOn && wakeOn && hasMic) {
                    if (wakeEngine?.isRunning() != true) wakeEngine?.start(scope)
                } else {
                    wakeEngine?.stop()
                    val statusMsg = when {
                        globalOn && !hasMic -> "Microphone permission needed"
                        globalOn && !wakeOn -> "Global Mode on (tap Speak or bubble)"
                        else -> if (p.gb("float_on", false)) "Floating bubble active (mic idle)" else "Stopped"
                    }
                    a.globalVoiceStatus.value = statusMsg
                    updateNotification(statusMsg)
                }

                // Auto-stop if nothing is enabled
                if (!globalOn && !p.gb("float_on", false) && !p.gb("glow_on", false)) {
                    stopSelf()
                }
            }
        }

        scope.launch {
            combine(a.settings.flow, a.voice.state, a.voice.level) { p, s, l -> Triple(p, s, l) }.collect { (p, s, l) ->
                if (Settings.canDrawOverlays(this@FloatingService)) applyGlow(p, s, l)
                val label = when (s) {
                    VoiceManager.St.IDLE -> if (a.wakeListeningActive.value) "Wake active: \"${p.g("wake_phrase", "Hey MAYA")}\"" else "Idle"
                    VoiceManager.St.LISTENING -> "Listening… ${a.voice.partial.value}"
                    VoiceManager.St.THINKING -> "Processing…"
                    VoiceManager.St.SPEAKING -> "Speaking…"
                }
                status?.text = label
                if (s != VoiceManager.St.IDLE) updateNotification(label)
            }
        }

        scope.launch {
            a.voice.partial.collect { part ->
                if (a.voice.state.value == VoiceManager.St.LISTENING) {
                    status?.text = getString(R.string.floating_listening_fmt, part)
                }
            }
        }

        scope.launch {
            a.pendingAction.collect { pending ->
                if (panel != null) renderConfirmationInPanel(pending)
            }
        }
    }

    private fun triggerGlobalVoiceTurn(preCapturedText: String?) {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            app.globalVoiceStatus.value = "Microphone permission missing"
            updateNotification("Microphone permission missing")
            return
        }
        wakeEngine?.pauseForActiveSession()
        if (Settings.canDrawOverlays(this) && panel == null && bubble != null) {
            val size = dp((56 * (last?.gf("float_size", 1f) ?: 1f)).toInt())
            togglePanel(size)
        }
        if (preCapturedText != null) {
            processSpokenText(preCapturedText)
        } else {
            val lang = last?.g("lang", "bn") ?: "bn"
            app.voice.listen(
                l = lang,
                onError = {
                    wakeEngine?.resumeAfterSession()
                },
                onFinal = { spoken ->
                    processSpokenText(spoken)
                }
            )
        }
    }

    private fun processSpokenText(spoken: String) {
        activeVoiceJob?.cancel()
        app.ai.cancelActiveStream()
        app.clearPostSpeechAction()
        acquireWakeLock(3 * 60_000L)
        activeVoiceJob = scope.launch {
            val p = app.settings.flow.first()
            val lang = p.g("lang", "bn")
            val speed = p.gf("speed", 1f)
            val pitch = p.gf("pitch", 1.1f)
            val vol = p.gf("voice_volume", 1f)
            val voiceName = p.g("voice_name", "")
            var firstSentence = true

            val reply = app.assistant.respondStream(
                chatId = app.assistant.voiceChatId(),
                text = spoken,
                voice = true,
                onPartialText = { partialReply ->
                    status?.text = partialReply.take(120)
                },
                onSentenceReady = { sentence ->
                    if (p.gb("auto_speak", true)) {
                        app.voice.speakSegment(sentence, lang, speed, pitch, voiceName, vol, flush = firstSentence)
                        firstSentence = false
                    }
                }
            )
            if (reply.startsWith("⚠")) {
                app.clearPostSpeechAction()
                app.voice.state.value = VoiceManager.St.IDLE
                status?.text = reply
                wakeEngine?.resumeAfterSession()
            } else if (p.gb("auto_speak", true)) {
                app.voice.setAllSegmentsQueuedCallback {
                    app.consumePostSpeechAction()
                    wakeEngine?.resumeAfterSession()
                }
            } else {
                app.voice.state.value = VoiceManager.St.IDLE
                if (app.hasPendingPostSpeechAction()) {
                    delay(450L)
                    app.consumePostSpeechAction()
                }
                wakeEngine?.resumeAfterSession()
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun applyBubble(p: Preferences) {
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        if (!p.gb("float_on", false) && !p.gb("global_voice_on", false)) {
            hidePanel()
            return
        }
        val size = dp((58 * p.gf("float_size", 1f)).toInt())
        val dm = resources.displayMetrics
        bx = ((dm.widthPixels - size) * p.gf("float_x", 0.92f)).toInt()
        by = (dm.heightPixels * p.gf("float_y", 0.3f)).toInt()
        val pad = dp(3)
        val v = BubbleView(this).apply {
            setImageResource(R.drawable.maya_voice_doll)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setPadding(pad, pad, pad, pad)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF21113F.toInt(), 0xFF8B35FF.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xFFFF5CE0.toInt())
            }
            elevation = 16f
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = bx; y = by }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(e.rawX - sx) > 12 || kotlin.math.abs(e.rawY - sy) > 12) moved = true
                    lp.x = ox + (e.rawX - sx).toInt()
                    lp.y = oy + (e.rawY - sy).toInt()
                    bx = lp.x; by = lp.y
                    runCatching { wm.updateViewLayout(view, lp) }
                    if (moved) hidePanel()
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    view.performClick()
                    togglePanel(size)
                }
            }
            true
        }
        runCatching { wm.addView(v, lp); bubble = v }
    }

    private fun hidePanel() {
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        status = null
        confirmBox = null
    }

    private fun togglePanel(size: Int) {
        if (panel != null) { hidePanel(); return }
        fun btn(t: String, f: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 12f
            setTextColor(Color.WHITE)
            setOnClickListener { f() }
        }
        val st = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            text = app.globalVoiceStatus.value
            setPadding(dp(6), dp(4), dp(6), dp(6))
        }
        status = st
        val cBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        confirmBox = cBox

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF0180D35.toInt())
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0xFF00C8FF.toInt())
            }
            addView(TextView(context).apply {
                setText(R.string.floating_title)
                setTextColor(0xFF00C8FF.toInt())
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            })
            addView(st)
            addView(cBox)
            addView(LinearLayout(context).apply {
                addView(btn(getString(R.string.floating_btn_speak)) { triggerGlobalVoiceTurn(null) })
                addView(btn(getString(R.string.floating_btn_stop)) {
                    activeVoiceJob?.cancel()
                    app.ai.cancelActiveStream()
                    app.voice.stopSpeaking()
                    app.voice.cancelListening()
                    wakeEngine?.resumeAfterSession()
                })
            })
            addView(LinearLayout(context).apply {
                addView(btn(getString(R.string.floating_btn_screen)) {
                    startActivity(Intent(context, ScreenCapturePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    hidePanel()
                })
                addView(btn(getString(R.string.floating_btn_app)) {
                    startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    hidePanel()
                })
                addView(btn(getString(R.string.floating_btn_hide)) { hidePanel() })
                addView(btn(getString(R.string.floating_btn_quit)) { stopListeningAndWake(); stopSelf() })
            })
        }
        renderConfirmationInPanel(app.pendingAction.value)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bx - dp(190)).coerceAtLeast(dp(8))
            y = by + size + dp(8)
        }
        runCatching { wm.addView(col, lp); panel = col }
    }

    private fun renderConfirmationInPanel(pending: com.mrluma.maya.tools.PendingAction?) {
        val box = confirmBox ?: return
        box.removeAllViews()
        if (pending == null) return
        box.addView(TextView(this).apply {
            text = getString(R.string.floating_confirm_fmt, pending.summary)
            setTextColor(0xFFE8B96A.toInt())
            textSize = 12f
            setPadding(dp(4), dp(4), dp(4), dp(4))
        })
        box.addView(LinearLayout(this).apply {
            addView(Button(context).apply {
                setText(R.string.floating_btn_confirm)
                isAllCaps = false
                textSize = 12f
                setOnClickListener {
                    scope.launch {
                        val res = ActionEngine.confirmPending(app)
                        status?.text = res
                        val p = last ?: return@launch
                        app.voice.speak(res, p.g("lang", "bn"), p.gf("speed", 1f), p.gf("pitch", 1.1f), p.g("voice_name", ""), p.gf("voice_volume", 1f))
                    }
                }
            })
            addView(Button(context).apply {
                setText(R.string.floating_btn_cancel)
                isAllCaps = false
                textSize = 12f
                setOnClickListener {
                    status?.text = ActionEngine.cancelPending(app)
                }
            })
        })
    }

    private fun applyGlow(p: Preferences, s: VoiceManager.St, l: Float) {
        val show = p.gb("glow_on", false) && (p.g("glow_mode", "always") == "always" || s == VoiceManager.St.SPEAKING || s == VoiceManager.St.LISTENING)
        if (!show) {
            glow?.let { runCatching { wm.removeView(it) } }
            glow = null
            return
        }
        if (glow == null) {
            val g = GlowView(this)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            runCatching { wm.addView(g, lp); glow = g }
        }
        glow?.apply {
            colorIdx = p.gi("glow_color", 0)
            intensity = p.gf("glow_light", 0.8f)
            level = if (s == VoiceManager.St.SPEAKING || s == VoiceManager.St.LISTENING) l.coerceAtLeast(0.25f) else 0.15f
        }
    }

    override fun onDestroy() {
        running = false
        stopListeningAndWake()
        releaseWakeLock()
        scope.cancel()
        listOf<View?>(bubble, panel, glow).forEach { v -> v?.let { runCatching { wm.removeView(it) } } }
        super.onDestroy()
    }
}

private class BubbleView(ctx: Context) : ImageView(ctx) {
    override fun performClick(): Boolean = super.performClick()
}

/** Light around the screen edge. Colour index 0 = rainbow (moves around the screen). */
class GlowView(ctx: Context) : View(ctx) {
    var colorIdx = 0
    var intensity = 0.8f
    var level = 0.2f
    private var phase = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f * resources.displayMetrics.density
        maskFilter = BlurMaskFilter(26f, BlurMaskFilter.Blur.NORMAL)
    }
    private val solid = intArrayOf(
        0, 0xFF00C8FF.toInt(), 0xFF269BFF.toInt(), 0xFF8B35FF.toInt(),
        0xFFFF4FA3.toInt(), 0xFFFF3030.toInt(), 0xFFFF9500.toInt(), 0xFF22FF6A.toInt(), 0xFFFFFFFF.toInt()
    )
    private val rainbow = intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED)
    private val solidGradientColors = IntArray(3)
    private val drawRect = RectF()
    private val rotMatrix = Matrix()
    private var cachedShader: SweepGradient? = null
    private var cachedW = -1
    private var cachedH = -1
    private var cachedColorIdx = -1

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onDraw(c: Canvas) {
        if (width <= 0 || height <= 0) return
        phase = (phase + 1.6f) % 360f
        if (cachedShader == null || cachedW != width || cachedH != height || cachedColorIdx != colorIdx) {
            val cols = if (colorIdx in 1..8) {
                val cVal = solid[colorIdx]
                solidGradientColors[0] = cVal
                solidGradientColors[1] = cVal
                solidGradientColors[2] = cVal
                solidGradientColors
            } else {
                rainbow
            }
            cachedShader = SweepGradient(width / 2f, height / 2f, cols, null)
            cachedW = width
            cachedH = height
            cachedColorIdx = colorIdx
        }
        val sg = cachedShader
        if (sg != null) {
            rotMatrix.setRotate(phase, width / 2f, height / 2f)
            sg.setLocalMatrix(rotMatrix)
            paint.shader = sg
        }
        paint.alpha = (255 * intensity * (0.4f + 0.6f * level)).toInt().coerceIn(0, 255)
        val inset = paint.strokeWidth / 2
        drawRect.set(inset, inset, width - inset, height - inset)
        c.drawRoundRect(drawRect, 60f, 60f, paint)
        postInvalidateOnAnimation()
    }
}
