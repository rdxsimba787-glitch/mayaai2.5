package com.mrluma.maya.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.mrluma.maya.data.*
import com.mrluma.maya.service.*
import com.mrluma.maya.tools.runOcr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
private fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    return tick
}

fun notifAccessOn(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
fun accessibilityOn(ctx: Context): Boolean = AccessibilityHelper.isServiceEnabled(ctx)

fun startAssistant(ctx: Context): String? {
    if (!Settings.canDrawOverlays(ctx)) return "Allow \"Display over other apps\" first (Permissions page)."
    if (!hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) return "Allow the microphone first (Permissions page)."
    ContextCompat.startForegroundService(ctx, Intent(ctx, FloatingService::class.java))
    return null
}

fun stopAssistant(ctx: Context) {
    ctx.startService(Intent(ctx, FloatingService::class.java).setAction(FloatingService.ACTION_STOP_SERVICE))
}

// ======================= GLOBAL VOICE ASSISTANT SETTINGS =======================
@Composable
fun GlobalVoiceScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val tick = rememberResumeTick()
    val prefs by vm.prefs.collectAsState()
    val globalOn = prefs.gb("global_voice_on", false)
    val wakeOn = prefs.gb("wake_word_on", true)
    var wakePhrase by remember(prefs) { mutableStateOf(prefs.g("wake_phrase", "Hey MAYA")) }
    val status by vm.globalVoiceStatus.collectAsState()
    val wakeActive by vm.wakeListeningActive.collectAsState()
    val micLevel by vm.wakeMicLevel.collectAsState()
    val activeVoice by vm.voice.activeVoiceLabel.collectAsState()
    val lang = prefs.g("lang", "bn")
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager

    val micReq = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setGlobalVoiceEnabled(ctx, true)
        else toast(ctx, "Microphone permission is required for Global Voice Mode.")
    }

    Page(nav, "Global Voice", "Hey MAYA & phone-wide voice assistant", Icons.Filled.RecordVoiceOver, MayaCyan) {
        key(tick) {
            val hasMic = hasPerm(ctx, Manifest.permission.RECORD_AUDIO)
            val svcRunning = FloatingService.running
            val batteryIgnored = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)

            // 6. Real Background Listening Status
            MCard("Background Listening Status") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (svcRunning && wakeActive) Green else if (svcRunning) MayaCyan else Gold))
                    Text(
                        if (!svcRunning) "Stopped — background microphone is OFF" else status,
                        color = if (svcRunning && wakeActive) Green else p.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (svcRunning && wakeActive) {
                    Text("Live microphone activity:", color = p.sub, fontSize = 12.sp)
                    LinearProgressIndicator(
                        progress = { micLevel.coerceIn(0.03f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = MayaCyan,
                        trackColor = p.bg
                    )
                }
                Body("Status reflects actual Android service and AudioRecord state. When stopped, MAYA never listens.")
            }

            // 1 & 2. Enable / Disable Global Voice Mode + 12. Stop Listening
            MCard("Global Voice Mode") {
                SwitchRow(
                    "Enable Global Voice Mode",
                    globalOn && svcRunning,
                    { on ->
                        if (on) {
                            if (!hasMic) micReq.launch(Manifest.permission.RECORD_AUDIO)
                            else vm.setGlobalVoiceEnabled(ctx, true)?.let { toast(ctx, it) }
                        } else {
                            vm.setGlobalVoiceEnabled(ctx, false)
                        }
                    },
                    "Allows \"Hey MAYA\" and floating mic controls over YouTube, Chrome, WhatsApp, and Home Screen."
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn(
                        "Disable Global Mode",
                        { vm.setGlobalVoiceEnabled(ctx, false); toast(ctx, "Global Voice Mode disabled") },
                        Modifier.weight(1f).testTag("global_disable_btn"),
                        color = Gold,
                        enabled = globalOn || svcRunning
                    )
                    PBtn(
                        "Stop Listening",
                        { vm.stopGlobalListeningNow(ctx); toast(ctx, "Listening stopped immediately") },
                        Modifier.weight(1f).testTag("global_stop_listening_btn"),
                        color = Red
                    )
                }
            }

            // 3 & 4. Wake Word & Wake Phrase
            MCard("Wake Word Engine") {
                SwitchRow(
                    "Enable \"Hey MAYA\" Wake Word",
                    wakeOn,
                    { vm.setB("wake_word_on", it) },
                    "Low-power local Voice Activity Detection listens for your wake phrase while Global Mode is ON."
                )
                MField(wakePhrase, { wakePhrase = it }, "Wake Phrase (default: Hey MAYA)")
                PBtn("Save Wake Phrase", {
                    vm.set("wake_phrase", wakePhrase.trim().ifBlank { "Hey MAYA" })
                    toast(ctx, "Wake phrase saved")
                }, filled = true)
            }

            // 5 & 11. Microphone Permission & Battery Optimization
            MCard("Permissions & Battery Guidance") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Microphone Permission", color = p.text, modifier = Modifier.weight(1f))
                    Text(if (hasMic) "ALLOWED" else "REQUIRED", color = if (hasMic) Green else Gold, fontSize = 12.sp)
                }
                if (!hasMic) {
                    PBtn("Grant Microphone Permission", { micReq.launch(Manifest.permission.RECORD_AUDIO) }, filled = true)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Battery Optimization", color = p.text, modifier = Modifier.weight(1f))
                    Text(if (batteryIgnored) "UNRESTRICTED" else "OPTIMIZED", color = if (batteryIgnored) Green else Gold, fontSize = 12.sp)
                }
                Body("Some Android OEMs pause background microphone services under battery saver or when another app (like a phone call) holds exclusive mic focus. On Android 14+, background services cannot auto-start at boot; start Global Mode from here when needed.")
                if (!batteryIgnored) {
                    PBtn("Open Battery Optimization Settings", {
                        BatteryOptimizationHelper.openBatteryOptimizationSettings(ctx)
                    })
                }
                if (!Settings.canDrawOverlays(ctx)) {
                    PBtn("Enable Floating Overlay (Optional HUD)", {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    })
                }
            }

            // 7, 8, 9, 10. Female Voice, Speed, Volume, Language
            MCard("Voice & Language Controls") {
                Body("Active voice: $activeVoice", MayaCyan)
                PBtn("Choose Female Voice →", { nav.navigate("voicepack") })
                MSlider(prefs.gf("speed", 1f), { vm.set("speed", it.toString()) }, 0.5f..2f) { "Voice Speed: ${"%.2f".format(Locale.US, it)}x" }
                MSlider(prefs.gf("voice_volume", 1f), { vm.set("voice_volume", it.toString()) }, 0.1f..1f) { "Voice Volume: ${(it * 100).toInt()}%" }
                Text("Language Selection", color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("bn" to "বাংলা", "bn-en" to "Banglish", "en" to "English").forEach { (k, label) ->
                        PBtn(label, { vm.set("lang", k) }, Modifier.weight(1f), filled = lang == k)
                    }
                }
            }

            // 13. Privacy Information
            MCard("Privacy Information") {
                Body("• MAYA displays a persistent Android foreground notification whenever Global Voice Mode or the microphone service is active.")
                Body("• Wake-word VAD measures local RMS audio energy in RAM only; raw audio is never recorded or saved to disk.")
                Body("• You can tap \"Stop Listening\" in the notification or on this screen at any time to immediately release the microphone.")
            }
        }
    }
}

// ======================= PERMISSIONS =======================
private data class Perm(val name: String, val why: String, val granted: Boolean?, val note: String? = null, val enable: (() -> Unit)? = null)

@Composable
fun PermissionsScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val tick = rememberResumeTick()
    var bump by remember { mutableIntStateOf(0) }
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bump++ }
    fun open(a: String, uri: String? = null) = ctx.startActivity(Intent(a).apply { if (uri != null) data = Uri.parse(uri) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val perms = listOf(
        Perm("Microphone", "Listen to your voice and power Global Voice Mode.", hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) { req.launch(Manifest.permission.RECORD_AUDIO) },
        Perm("Contacts (Phone Actions)", "Search phone contacts when you ask MAYA to call or message someone.", hasPerm(ctx, Manifest.permission.READ_CONTACTS)) { req.launch(Manifest.permission.READ_CONTACTS) },
        Perm("Phone Calls", "Place confirmed phone calls directly (falls back to Dialer if not granted).", hasPerm(ctx, Manifest.permission.CALL_PHONE)) { req.launch(Manifest.permission.CALL_PHONE) },
        Perm("Camera", "Camera Vision takes a photo only when you tap Capture.", hasPerm(ctx, Manifest.permission.CAMERA)) { req.launch(Manifest.permission.CAMERA) },
        Perm("Notifications", "Show reminders and the active Global Voice notification.", Build.VERSION.SDK_INT < 33 || hasPerm(ctx, Manifest.permission.POST_NOTIFICATIONS)) { if (Build.VERSION.SDK_INT >= 33) req.launch(Manifest.permission.POST_NOTIFICATIONS) },
        Perm("Notification access", "Read WhatsApp, Messenger and Telegram notification text to suggest replies.", notifAccessOn(ctx)) { open("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS") },
        Perm("Accessibility (screen & phone control)", "Read visible buttons, scroll, go Home/Back, and assist with screen navigation. Never reads passwords.", accessibilityOn(ctx)) { AccessibilityHelper.openAccessibilitySettings(ctx) },
        Perm("Display over other apps", "Floating MAYA HUD, bubble, and Edge Glow.", Settings.canDrawOverlays(ctx)) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${ctx.packageName}") },
        Perm("Screen capture", "Asked by Android every time you start a Screen Scan. Cannot be pre-granted.", null, "Per use"),
        Perm("Run commands in Termux", "Lets MAYA ask Termux to run a command after you approve it.", hasPerm(ctx, "com.termux.permission.RUN_COMMAND")) { req.launch("com.termux.permission.RUN_COMMAND") },
        Perm("Run in background (no battery limit)", "Helps keep Global Voice Mode responsive.", BatteryOptimizationHelper.isIgnoringBatteryOptimizations(ctx)) { BatteryOptimizationHelper.openBatteryOptimizationSettings(ctx) }
    )
    Page(nav, "Permissions", "Privacy & Android access controls", Icons.Filled.VerifiedUser, Color(0xFF2FA88A)) {
        key(tick, bump) {
            perms.forEach { pr ->
                Column(Modifier.fillMaxWidth().glass(22.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pr.name, color = p.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(when (pr.granted) { true -> "ALLOWED"; false -> "NEEDS ACCESS"; null -> pr.note ?: "" }, color = when (pr.granted) { true -> Green; false -> Gold; null -> p.sub }, fontSize = 12.sp, letterSpacing = 1.sp)
                    }
                    Body(pr.why)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (pr.granted == false && pr.enable != null) PBtn("Enable", { pr.enable.invoke() }, filled = true)
                        if (pr.granted != null) PBtn("Open Android Settings", { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}") })
                    }
                }
            }
        }
        Body("MAYA asks for each permission only when you press Enable. It never secretly captures audio, screens, or sends messages.")
    }
}

// ======================= AUTOMATION =======================
@Composable
fun AutomationScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val tick = rememberResumeTick()
    val prefs by vm.prefs.collectAsState(); val inc by vm.incoming.collectAsState()
    val master = prefs.gb("msg_master", true); val paused = prefs.g("msg_paused", "0") == "1"
    val nOn = notifAccessOn(ctx); val aOn = accessibilityOn(ctx); val sOn = FloatingService.running
    val ready = master && !paused && nOn
    fun row(l: String, v: String, ok: Boolean) = @Composable { Row(Modifier.fillMaxWidth()) { Text(l, color = p.sub, modifier = Modifier.weight(1f)); Text(v, color = if (ok) Green else Gold) } }
    Page(nav, "Automation", "Message capture and background status", Icons.Filled.Bolt, Color(0xFF3D7BFF)) {
        key(tick) {
            MCard {
                Text(if (ready) "● Message capture is ON" else if (paused) "● Paused" else "● Not ready", color = if (ready) Green else Gold, fontSize = 20.sp)
                row("Background assistant", if (sOn) "Running" else "Stopped", sOn)()
                row("Notification access", if (nOn) "Connected" else "Not allowed", nOn)()
                row("Accessibility", if (aOn) "Enabled" else "Off", aOn)()
                row("WhatsApp capture", if (prefs.gb("cap_com.whatsapp", true)) "On" else "Off", prefs.gb("cap_com.whatsapp", true))()
                row("Messenger capture", if (prefs.gb("cap_com.facebook.orca", true)) "On" else "Off", prefs.gb("cap_com.facebook.orca", true))()
                row("Captured messages waiting", inc.size.toString(), true)()
                Body("MAYA only captures notifications and prepares drafts. It never answers on its own: you confirm and press Send.")
            }
        }
        MCard("Master switch") {
            SwitchRow("Message capture (WhatsApp, WhatsApp Business, Messenger, Telegram)", master, { vm.setB("msg_master", it) }, "Off = MAYA stores nothing from notifications.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("Pause", { vm.set("msg_paused", "1") }, color = Gold, enabled = !paused)
                PBtn("Resume", { vm.set("msg_paused", "0") }, color = Green, enabled = paused)
                PBtn("Stop all", { vm.setB("msg_master", false); vm.set("msg_paused", "0"); stopAssistant(ctx) }, color = Red)
            }
        }
        MCard("Phone control") {
            if (!aOn) PBtn("Enable Accessibility service", { AccessibilityHelper.openAccessibilitySettings(ctx) }, filled = true)
            else Body("Voice commands active: \"open <app>\", \"call <contact>\", \"message <contact> on WhatsApp\", \"what is on my screen\", \"find <button>\", \"go home\", \"scroll down/up\".")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("Messages & drafts →", { nav.navigate("messages") })
            PBtn("Global Voice →", { nav.navigate("globalvoice") }, filled = true)
        }
    }
}

// ======================= SCREEN SCAN =======================
@Composable
fun ScanScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val bmp by vm.a.scanBitmap.collectAsState(); val busy by vm.a.scanBusy.collectAsState()
    var out by remember { mutableStateOf("") }; var work by remember { mutableStateOf(false) }
    var delaySec by remember { mutableIntStateOf(6) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ScreenCaptureService::class.java).putExtra("code", r.resultCode).putExtra("data", r.data).putExtra("delay", delaySec * 1000L))
            (ctx as? Activity)?.moveTaskToBack(true)
        } else toast(ctx, "Screen capture was not allowed.")
    }
    DisposableEffect(Unit) { onDispose { vm.a.scanBitmap.value = null } }
    fun ai(q: String) {
        val b = bmp ?: return; work = true; out = ""
        scope.launch {
            if (!vm.ensureAiAccess()) { work = false; return@launch }
            val extra = MayaAccessibilityService.instance?.visibleButtons()?.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "\nVisible clickable labels from Accessibility: $it" } ?: ""
            out = vm.a.assistant.oneShot("You are MAYA, explaining a phone screenshot. Answer in the user's language. Do not repeat passwords, OTPs, PINs or card numbers; if you see any, warn the user.", q + extra, b.toJpegB64()).getOrElse { "⚠ ${it.message}" }; work = false
        }
    }
    Page(nav, "Screen Scan", "Screen Vision & visual understanding", Icons.Filled.Fullscreen, Color(0xFF2BA7A0)) {
        MCard("Scan") {
            Body("Android will ask your permission. After you allow, MAYA goes to the background, waits, takes ONE screenshot and stops. A notification shows while it runs.")
            MSlider(delaySec.toFloat(), { delaySec = it.toInt() }, 2f..15f) { "Wait $delaySec seconds so you can open the screen to scan" }
            PBtn(if (busy) "Scanning…" else "Start scan", { launcher.launch((ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent()) }, filled = true, enabled = !busy)
            Text("⚠ Never scan screens showing passwords, OTPs, PINs or banking details.", color = Gold, fontSize = 13.sp)
        }
        bmp?.let { b ->
            Image(b.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(18.dp)))
            MCard("Analyze") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Explain", { ai("Explain what this screen is and what it is for.") }, enabled = !work); PBtn("Find errors", { ai("Is there an error, warning or problem on this screen? Explain and how to fix it.") }, enabled = !work) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Next actions", { ai("List the buttons you can see and suggest the most useful next actions.") }, enabled = !work); PBtn("OCR text", { work = true; scope.launch { out = runOcr(b).ifBlank { "No Latin text found. Use Explain for Bengali/Hindi text." }; work = false } }, enabled = !work) }
                PBtn("Visible buttons (Accessibility)", { out = MayaAccessibilityService.instance?.visibleButtons()?.joinToString("\n• ", "• ") ?: "Enable the Accessibility service first." })
            }
        }
        if (work) LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent)
        if (out.isNotBlank()) MCard("Result") { MarkdownText(out, p.text); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Copy", { copyText(ctx, out) }); PBtn("Read aloud", { vm.speak(out) }) } }
        if (bmp != null) PBtn("Delete screenshot", { vm.a.scanBitmap.value = null; out = "" }, color = Red)
    }
}

// ======================= EDGE GLOW =======================
@Composable
fun GlowScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val prefs by vm.prefs.collectAsState(); val tick = rememberResumeTick()
    val cols = listOf(Color.Transparent, Color(0xFF00C8FF), Color(0xFF269BFF), Color(0xFF8B35FF), Color(0xFFFF4FA3), Color(0xFFFF3030), Color(0xFFFF9500), Color(0xFF22FF6A), Color.White)
    val sel = prefs.gi("glow_color", 0)
    Page(nav, "Edge Glow", "Screen-edge light while MAYA listens", Icons.Filled.Star, Color(0xFFC9A04B)) {
        MCard {
            SwitchRow("Edge Glow: a light around the screen edge while MAYA's background assistant runs", prefs.gb("glow_on", false), {
                vm.setB("glow_on", it); if (it) startAssistant(ctx)?.let { m -> toast(ctx, m); vm.setB("glow_on", false) }
            })
            Text("The glow shows only while the background assistant is running.", color = Gold, fontSize = 13.sp)
            key(tick) { if (!Settings.canDrawOverlays(ctx)) PBtn("Allow display over other apps", { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, filled = true) }
        }
        MCard("When should it glow?") {
            ChoiceRow("Always on", "Glows all the time while MAYA is on.", prefs.g("glow_mode", "always") == "always") { vm.set("glow_mode", "always") }
            ChoiceRow("Only while listening or speaking", "Fades in with voice activity.", prefs.g("glow_mode", "always") == "speak") { vm.set("glow_mode", "speak") }
        }
        MCard("Colour") {
            cols.chunked(5).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { c -> val i = cols.indexOf(c)
                        Box(Modifier.size(52.dp).clip(CircleShape).background(if (i == 0) Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)) else Brush.linearGradient(listOf(c, c)))
                            .border(if (sel == i) 3.dp else 1.dp, if (sel == i) Color.White else p.border, CircleShape).clickable { vm.set("glow_color", i.toString()) })
                    }
                }
            }
            Body(if (sel == 0) "Rainbow (moves around the screen)" else "Solid colour")
        }
        MCard { MSlider(prefs.gf("glow_light", 0.8f), { vm.set("glow_light", it.toString()) }, 0.2f..1f) { "Light: ${(it * 100).toInt()}%" } }
    }
}

// ======================= FLOATING AVATAR =======================
@Composable
fun FloatingScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val prefs by vm.prefs.collectAsState(); val tick = rememberResumeTick()
    val micReq = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Page(nav, "Floating Avatar", "MAYA bubble over other apps", Icons.Filled.Layers, Color(0xFF7A6CF0)) {
        key(tick) {
            MCard("Background assistant") {
                val on = FloatingService.running
                Text(if (on) "● Running (see the notification)" else "● Stopped", color = if (on) Green else Gold)
                Body("Android needs a visible notification while MAYA runs in the background. Tap Stop Listening or Stop in that notification anytime.")
                if (!Settings.canDrawOverlays(ctx)) PBtn("Allow display over other apps", { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, filled = true)
                if (!hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) PBtn("Allow microphone", { micReq.launch(Manifest.permission.RECORD_AUDIO) }, filled = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Start", { startAssistant(ctx)?.let { toast(ctx, it) } }, filled = true, enabled = !on)
                    PBtn("Stop assistant", { stopAssistant(ctx) }, color = Red, enabled = on)
                }
            }
        }
        MCard("Floating bubble") {
            SwitchRow("Show a small MAYA bubble over other apps", prefs.gb("float_on", false), { vm.setB("float_on", it); if (it) startAssistant(ctx)?.let { m -> toast(ctx, m); vm.setB("float_on", false) } })
            Body("Drag to move. Tap to open the mini assistant (Speak, Stop, Screen, App, Hide, Quit).")
            MSlider(prefs.gf("float_size", 1f), { vm.set("float_size", it.toString()) }, 0.6f..1.8f) { "Size: ${(it * 100).toInt()}%" }
            MSlider(prefs.gf("float_x", 0.92f), { vm.set("float_x", it.toString()) }, 0f..1f) { "Left / right: ${(it * 100).toInt()}%" }
            MSlider(prefs.gf("float_y", 0.3f), { vm.set("float_y", it.toString()) }, 0f..1f) { "Up / down: ${(it * 100).toInt()}% from the top" }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("Reset position", { vm.set("float_size", "1"); vm.set("float_x", "0.92"); vm.set("float_y", "0.3") })
                PBtn("Test (6 s)", { startAssistant(ctx)?.let { toast(ctx, it) } ?: scope.launch { val was = prefs.gb("float_on", false); vm.setB("float_on", true); delay(6000); vm.setB("float_on", was) } })
            }
        }
    }
}
