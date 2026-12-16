package com.mrluma.maya.ui

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavController
import com.mrluma.maya.R
import com.mrluma.maya.data.AccessState
import com.mrluma.maya.data.g
import com.mrluma.maya.service.FloatingService
import com.mrluma.maya.voice.VoiceManager
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Original procedural MAYA avatar scene (preserved alongside bundled V2.5 character art). */
@Composable
fun AvatarScene(style: Int, speaking: Boolean, level: Float, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "av")
    val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "ph")
    val bob by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    val sky = when (style) {
        1 -> listOf(Color(0xFF020B2E), Color(0xFF0A3CC0), Color(0xFF14C8FF))
        2 -> listOf(Color(0xFF3A1A6E), Color(0xFFB06CF0), Color(0xFFFFB3E6))
        else -> listOf(MayaMainBg, Color(0xFF3D1D8A), MayaElectricPurple)
    }
    val dress = when (style) { 1 -> MayaNeonBlue; 2 -> Color(0xFFFF7CC8); else -> MayaElectricPurple }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRect(Brush.verticalGradient(sky))
        drawCircle(Color.White.copy(0.14f), w * 0.17f, Offset(w * 0.8f, h * 0.15f))
        drawCircle(Color.White.copy(0.92f), w * 0.09f, Offset(w * 0.8f, h * 0.15f))
        for (i in 0 until 44) {
            val x = ((i * 97) % 100) / 100f * w; val y = ((i * 53) % 62) / 100f * h
            drawCircle(Color.White.copy(0.25f + 0.6f * abs(sin(ph * 2 * PI.toFloat() * 2 + i))), 1.5f + (i % 3), Offset(x, y))
        }
        drawOval(sky[2].copy(0.45f), Offset(w * 0.05f, h * 0.8f), Size(w * 0.9f, h * 0.1f))
        for (i in 0 until 18) {
            val x = ((i * 61) % 100) / 100f * w; val y = h * (1f - ((ph + i / 18f) % 1f))
            drawCircle(Color.White.copy(0.45f), 3f + (i % 4), Offset(x, y))
        }
        val s = minOf(w, h * 0.74f / 1.62f); val cx = w / 2; val top = h * 0.12f + bob * 8f
        drawCircle(Brush.radialGradient(listOf(sky[2].copy(0.45f), Color.Transparent), Offset(cx, top + 0.6f * s), (0.8f * s).coerceAtLeast(1f)), 0.8f * s, Offset(cx, top + 0.6f * s))
        drawAvatar(cx, top, s, speaking, level, ph, dress, sky[2])
    }
}

private fun DrawScope.drawAvatar(cx: Float, top: Float, s: Float, speaking: Boolean, level: Float, ph: Float, dress: Color, accent: Color) {
    val hair = Color(0xFF2A1238); val skin = Color(0xFFFFE0D2)
    drawOval(hair, Offset(cx - 0.19f * s, top + 0.08f * s), Size(0.38f * s, 0.5f * s))
    drawRoundRect(hair, Offset(cx - 0.21f * s, top + 0.3f * s), Size(0.11f * s, 0.55f * s), CornerRadius(0.05f * s))
    drawRoundRect(hair, Offset(cx + 0.10f * s, top + 0.3f * s), Size(0.11f * s, 0.55f * s), CornerRadius(0.05f * s))
    drawRect(skin, Offset(cx - 0.03f * s, top + 0.40f * s), Size(0.06f * s, 0.1f * s))
    val body = Path().apply {
        moveTo(cx - 0.15f * s, top + 0.48f * s); lineTo(cx + 0.15f * s, top + 0.48f * s); lineTo(cx + 0.1f * s, top + 0.78f * s)
        quadraticBezierTo(cx + 0.32f * s, top + 1.1f * s, cx + 0.3f * s, top + 1.5f * s); lineTo(cx - 0.3f * s, top + 1.5f * s)
        quadraticBezierTo(cx - 0.32f * s, top + 1.1f * s, cx - 0.1f * s, top + 0.78f * s); close()
    }
    drawPath(body, Brush.verticalGradient(listOf(dress, dress.copy(0.55f)), top + 0.48f * s, top + 1.5f * s))
    drawPath(body, accent, style = Stroke(3f))
    drawRoundRect(dress, Offset(cx - 0.21f * s, top + 0.48f * s), Size(0.065f * s, 0.34f * s), CornerRadius(0.03f * s))
    drawRoundRect(dress, Offset(cx + 0.145f * s, top + 0.48f * s), Size(0.065f * s, 0.34f * s), CornerRadius(0.03f * s))
    drawCircle(skin, 0.032f * s, Offset(cx - 0.18f * s, top + 0.85f * s)); drawCircle(skin, 0.032f * s, Offset(cx + 0.18f * s, top + 0.85f * s))
    drawRect(skin, Offset(cx - 0.09f * s, top + 1.5f * s), Size(0.035f * s, 0.08f * s)); drawRect(skin, Offset(cx + 0.055f * s, top + 1.5f * s), Size(0.035f * s, 0.08f * s))
    drawOval(Color.White, Offset(cx - 0.13f * s, top + 1.57f * s), Size(0.1f * s, 0.04f * s)); drawOval(Color.White, Offset(cx + 0.03f * s, top + 1.57f * s), Size(0.1f * s, 0.04f * s))
    drawOval(skin, Offset(cx - 0.12f * s, top + 0.14f * s), Size(0.24f * s, 0.3f * s))
    val fringe = Path().apply {
        moveTo(cx - 0.135f * s, top + 0.3f * s); cubicTo(cx - 0.14f * s, top + 0.06f * s, cx + 0.14f * s, top + 0.06f * s, cx + 0.135f * s, top + 0.3f * s)
        quadraticBezierTo(cx + 0.08f * s, top + 0.2f * s, cx + 0.02f * s, top + 0.25f * s); quadraticBezierTo(cx - 0.05f * s, top + 0.17f * s, cx - 0.135f * s, top + 0.3f * s); close()
    }
    drawPath(fringe, hair)
    drawOval(accent, Offset(cx + 0.07f * s, top + 0.09f * s), Size(0.05f * s, 0.035f * s)); drawOval(accent.copy(0.8f), Offset(cx + 0.105f * s, top + 0.075f * s), Size(0.05f * s, 0.035f * s))
    val blink = if ((ph * 5f) % 1f > 0.93f) 0.12f else 1f
    for (dx in listOf(-0.055f, 0.055f)) {
        val eh = 0.032f * s * blink; val ex = cx + dx * s; val ey = top + 0.315f * s
        drawOval(Color.White, Offset(ex - 0.026f * s, ey - eh), Size(0.052f * s, 2 * eh))
        drawOval(Color(0xFF6A3BD0), Offset(ex - 0.018f * s, ey - eh * 0.9f), Size(0.036f * s, 1.8f * eh))
        if (blink > 0.5f) drawCircle(Color.White, 0.006f * s, Offset(ex - 0.006f * s, ey - eh * 0.4f))
    }
    drawCircle(Color(0xFFFF8FB0).copy(0.35f), 0.022f * s, Offset(cx - 0.08f * s, top + 0.37f * s)); drawCircle(Color(0xFFFF8FB0).copy(0.35f), 0.022f * s, Offset(cx + 0.08f * s, top + 0.37f * s))
    if (speaking) {
        val open = 0.006f * s + (0.012f * s + level * 0.03f * s) * abs(sin(ph * 90f))
        drawOval(Color(0xFFB03060), Offset(cx - 0.022f * s, top + 0.385f * s), Size(0.044f * s, open * 2))
    } else drawArc(Color(0xFFD05070), 20f, 140f, false, Offset(cx - 0.027f * s, top + 0.37f * s), Size(0.054f * s, 0.03f * s), style = Stroke(3f))
}

/** Subtle floating glowing neon particles and ambient purple-blue lighting overlay. */
@Composable
fun NeonParticleLayer(speaking: Boolean, level: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "particles")
    val ph by t.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "p")
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val glowBoost = if (speaking) 0.08f + level * 0.18f else 0.05f
        drawCircle(
            Brush.radialGradient(listOf(MayaElectricPurple.copy(alpha = glowBoost), Color.Transparent), Offset(w * 0.2f, h * 0.25f), (w * 0.65f).coerceAtLeast(1f)),
            radius = w * 0.65f,
            center = Offset(w * 0.2f, h * 0.25f)
        )
        drawCircle(
            Brush.radialGradient(listOf(MayaNeonBlue.copy(alpha = glowBoost), Color.Transparent), Offset(w * 0.85f, h * 0.55f), (w * 0.6f).coerceAtLeast(1f)),
            radius = w * 0.6f,
            center = Offset(w * 0.85f, h * 0.55f)
        )
        for (i in 0 until 24) {
            val x = ((i * 73 + 19) % 100) / 100f * w
            val y = h * (1f - ((ph + i / 24f) % 1f))
            val alpha = 0.22f + 0.45f * abs(sin(ph * 2f * PI.toFloat() + i))
            val col = if (i % 2 == 0) MayaCyan else MayaElectricPurple
            drawCircle(col.copy(alpha = alpha), radius = 2.5f + (i % 4), center = Offset(x, y))
        }
    }
}

@Composable
fun Waveform(level: Float, active: Boolean, color: Color, modifier: Modifier = Modifier, bars: Int = 28) {
    val t = rememberInfiniteTransition(label = "w")
    val ph by t.animateFloat(0f, 12.566f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "p")
    Canvas(modifier) {
        val bw = size.width / (bars * 1.6f); val gap = bw * 0.6f
        for (i in 0 until bars) {
            val env = sin(PI * i / (bars - 1)).toFloat()
            val amp = if (active) (0.28f + 0.72f * level) * abs(sin(ph + i * 0.55f)) else 0.08f + 0.05f * abs(sin(ph + i * 0.3f))
            val hh = size.height * (0.14f + 0.86f * amp * env).coerceAtMost(1f)
            val barBrush = Brush.verticalGradient(listOf(MayaCyan, MayaNeonBlue, MayaElectricPurple))
            drawRoundRect(barBrush, Offset(i * (bw + gap), (size.height - hh) / 2), Size(bw, hh), CornerRadius(bw / 2))
        }
    }
}

@Composable
fun MayaLogo(small: Boolean = false, active: Boolean = false, level: Float = 0f) {
    val t = rememberInfiniteTransition(label = "logoWave")
    val ph by t.animateFloat(0f, 6.283f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "lp")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(if (small) 28.dp else 44.dp, if (small) 32.dp else 48.dp)) {
                val hs = listOf(0.42f, 0.72f, 1f, 0.72f, 0.42f)
                val bw = size.width / 8f
                hs.forEachIndexed { i, base ->
                    val dyn = if (active) (base * (0.65f + 0.45f * level * abs(sin(ph + i)))).coerceIn(0.25f, 1f)
                    else base * (0.85f + 0.15f * abs(sin(ph + i * 0.7f)))
                    drawRoundRect(
                        Brush.verticalGradient(listOf(MayaCyan, MayaNeonBlue, MayaElectricPurple)),
                        Offset(i * bw * 1.6f, size.height * (1 - dyn) / 2),
                        Size(bw, size.height * dyn),
                        CornerRadius(bw / 2)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "MAYA AI",
                color = Color.White,
                fontSize = if (small) 22.sp else 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp
            )
        }
        Text(
            "Your Voice, My World",
            color = Color(0xFFB9AED0),
            fontSize = if (small) 12.sp else 16.sp,
            fontStyle = FontStyle.Italic,
            fontFamily = FontFamily.Serif
        )
    }
}

@Composable
private fun HomeBackgroundLayer(style: String, customBmp: androidx.compose.ui.graphics.ImageBitmap?, speaking: Boolean, level: Float) {
    val t = rememberInfiniteTransition(label = "charBob")
    val bob by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "cb")
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF12082B), Color(0xFF21113F), Color(0xFF180D35))))
    ) {
        val sceneModifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 114.dp)
        when (style) {
            "custom" -> {
                if (customBmp != null) {
                    Image(customBmp, "Custom assistant background", sceneModifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                } else {
                    Image(painterResource(R.drawable.maya_bg_neon_room), "MAYA AI environment", sceneModifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                }
            }
            "char_classic", "char_holo", "char_blazer" -> {
                val res = when (style) {
                    "char_holo" -> R.drawable.maya_char_holo
                    "char_blazer" -> R.drawable.maya_char_blazer
                    else -> R.drawable.maya_char_classic
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(top = 116.dp, bottom = 148.dp)
                        .offset(y = bob.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(res),
                        contentDescription = "MAYA AI assistant character",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            }
            "0", "1", "2" -> AvatarScene(style.toIntOrNull() ?: 0, speaking, level, sceneModifier)
            else -> {
                Image(
                    painterResource(R.drawable.maya_bg_neon_room),
                    contentDescription = "MAYA AI futuristic neon room",
                    modifier = sceneModifier,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter
                )
            }
        }
    }
    NeonParticleLayer(speaking = speaking, level = level, modifier = Modifier.fillMaxSize())
}

@Composable
fun HomeScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val prefs by vm.prefs.collectAsState()
    val st by vm.voice.state.collectAsState()
    val level by vm.voice.level.collectAsState()
    val partial by vm.voice.partial.collectAsState()
    val err by vm.voice.error.collectAsState()
    val reply by vm.lastReply.collectAsState()
    val weather by vm.weather.collectAsState()
    val wErr by vm.weatherErr.collectAsState()
    val pending by vm.pendingAction.collectAsState()
    val globalStatus by vm.globalVoiceStatus.collectAsState()
    val wakeActive by vm.wakeListeningActive.collectAsState()
    val access by vm.accessState.collectAsState()
    val trialSec by vm.trialRemainingSec.collectAsState()

    var chooser by remember { mutableStateOf(false) }
    var cityDialog by remember { mutableStateOf(false) }
    var widgetDialog by remember { mutableStateOf(false) }
    var menuDrawerOpen by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = menuDrawerOpen) { menuDrawerOpen = false }

    val style = prefs.g("avatar_style", "neon_room")
    val ts = prefs.g("avatar_ts", "0")
    val configuredCity = prefs.g("city", "")
    val custom = remember(ts, style) {
        if (style == "custom") File(ctx.filesDir, "avatar.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.asImageBitmap() else null
    }
    val speaking = st == VoiceManager.St.SPEAKING
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startVoiceTurn() else toast(ctx, "Microphone permission is needed to talk to MAYA.")
    }
    val onMic = {
        if (st == VoiceManager.St.IDLE && !hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            vm.toggleMic()
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && copyUriTo(ctx, uri, "avatar.jpg")) {
            vm.set("avatar_style", "custom")
            vm.set("avatar_ts", System.currentTimeMillis().toString())
            chooser = false
        }
    }

    LaunchedEffect(configuredCity) { vm.refreshWeather() }
    LaunchedEffect(err) { if (err != null) { delay(6000); vm.voice.error.value = null } }
    val now by produceState(Date()) { while (true) { value = Date(); delay(15_000) } }

    BoxWithConstraints(Modifier.fillMaxSize().background(MayaMainBg)) {
        val isWide = maxWidth >= 600.dp
        val sideBtnSize: Dp = if (isWide) 52.dp else 48.dp
        val micBtnSize: Dp = if (isWide) 74.dp else 66.dp
        val contentMaxW = if (isWide) 580.dp else maxWidth

        HomeBackgroundLayer(style, custom, speaking, level)

        // Top dark header band fading softly just where the background scene begins
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(128.dp)
                .background(Brush.verticalGradient(listOf(MayaMainBg, MayaMainBg.copy(alpha = 0.88f), MayaMainBg.copy(alpha = 0.40f), Color.Transparent)))
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(210.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB812082B), Color(0xEC100626))))
        )

        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = contentMaxW)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                // Reserve space for Top Floating Animated AI Capsule Widget layered above header & drawer
                Spacer(Modifier.height(48.dp))

                Spacer(Modifier.height(4.dp))

                // Header: Circular 3D Menu | Center MAYA AI Logo | Circular 3D Action
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Neon3DIconBtn(
                        icon = Icons.Filled.Menu,
                        contentDescription = "Open Menu",
                        onClick = { menuDrawerOpen = true },
                        modifier = Modifier.testTag("home_menu_button"),
                        size = 48.dp,
                        tint = MayaCyan,
                        round = true
                    )
                    MayaLogo(small = true, active = st == VoiceManager.St.LISTENING || speaking, level = level)
                    Neon3DIconBtn(
                        icon = Icons.Filled.AutoAwesome,
                        contentDescription = "Customize Background & Quick Controls",
                        onClick = { chooser = true },
                        modifier = Modifier.testTag("home_action_button"),
                        size = 48.dp,
                        tint = MayaCyan,
                        round = true
                    )
                }

                // Clear open space over the character's head and upper scene
                Spacer(Modifier.weight(1f))

                // Live Trial / Premium Status Badge Pill + Global Voice Pill placed cleanly above bottom controls
                Row(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isLocked = access is AccessState.Locked
                    val isPrem = access is AccessState.PremiumActive
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC21113F))
                            .border(
                                1.dp,
                                when {
                                    isPrem -> Green.copy(0.75f)
                                    isLocked -> Gold.copy(0.85f)
                                    else -> MayaElectricPurple.copy(0.75f)
                                },
                                RoundedCornerShape(50)
                            )
                            .clickable { nav.navigate("subscription") }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                            .testTag("home_access_pill"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isPrem) Green else if (isLocked) Gold else MayaCyan)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when (val stAcc = access) {
                                is AccessState.PremiumActive -> "Premium Active"
                                is AccessState.TrialActive -> if (stAcc.trialStarted) "Trial ${formatCountdown(trialSec)}" else "Trial ${stAcc.durationMinutes}m Ready"
                                is AccessState.Locked -> if (stAcc.offlineBlocked) "Verify Online" else "Trial Expired · Buy"
                                AccessState.Unverified -> "MAYA V2.5"
                            },
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (FloatingService.running) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xCC21113F))
                                .border(1.dp, if (wakeActive) MayaCyan else MayaNeonBlue.copy(0.6f), RoundedCornerShape(50))
                                .clickable { nav.navigate("globalvoice") }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (wakeActive) Green else MayaCyan))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                globalStatus,
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Pending Confirmation Card (Call / WhatsApp / Accessibility Tap)
                AnimatedVisibility(visible = pending != null) {
                    pending?.let { act ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .glass(22.dp)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Action Confirmation Required", color = MayaCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(act.summary, color = Color.White, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PBtn("Confirm", { vm.confirmPendingAction() }, Modifier.weight(1f).testTag("home_confirm_action"), filled = true)
                                PBtn("Cancel", { vm.cancelPendingAction() }, Modifier.weight(1f).testTag("home_cancel_action"), color = Red)
                            }
                        }
                    }
                }

                // Live streaming / latest reply card
                if (reply.isNotBlank() && st != VoiceManager.St.LISTENING) {
                    Text(
                        reply,
                        color = Color.White,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xC821113F))
                            .border(1.dp, MayaNeonBlue.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                            .padding(14.dp)
                    )
                }

                if (err != null) {
                    Text(err!!, color = Gold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }

                // Glassmorphism Weather Card — shown ONLY when real weather city is configured
                if (configuredCity.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .shadow(12.dp, RoundedCornerShape(28.dp), ambientColor = MayaNeonBlue, spotColor = MayaElectricPurple)
                            .clip(RoundedCornerShape(28.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xBF21113F), Color(0xBF180D35))))
                            .border(1.dp, Brush.horizontalGradient(listOf(MayaCyan.copy(0.6f), MayaElectricPurple.copy(0.6f))), RoundedCornerShape(28.dp))
                            .clickable { cityDialog = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Weather", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                weather?.let { "${it.city}: ${"%.0f".format(Locale.US, it.tempC)}°C, ${it.text}" }
                                    ?: wErr ?: "Loading $configuredCity…",
                                color = Color(0xFFB9AED0),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text(SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now), color = Color(0xFFB9AED0), fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Bottom Controls: LEFT Camera/Vision | CENTER Compact 3D Mic | RIGHT Text Chat
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally)
                ) {
                    Neon3DIconBtn(
                        icon = Icons.Filled.CameraAlt,
                        contentDescription = "Camera Vision",
                        onClick = { nav.navigate("camera") },
                        modifier = Modifier.testTag("home_camera_button"),
                        size = sideBtnSize,
                        tint = MayaCyan,
                        round = true,
                        glowColor = MayaNeonBlue
                    )

                    Large3DMicButton(
                        st = st,
                        level = level,
                        size = micBtnSize,
                        onClick = onMic,
                        modifier = Modifier.testTag("home_mic_button")
                    )

                    Neon3DIconBtn(
                        icon = Icons.Filled.ChatBubbleOutline,
                        contentDescription = "Text Chat",
                        onClick = { nav.navigate("chats") },
                        modifier = Modifier.testTag("home_chat_button"),
                        size = sideBtnSize,
                        tint = MayaCyan,
                        round = true,
                        glowColor = MayaElectricPurple
                    )
                }

                Waveform(
                    level = level,
                    active = st == VoiceManager.St.LISTENING || speaking,
                    color = MayaCyan,
                    modifier = Modifier.fillMaxWidth().height(26.dp).padding(top = 6.dp)
                )

                Text(
                    when (st) {
                        VoiceManager.St.IDLE -> "Tap microphone to speak"
                        VoiceManager.St.LISTENING -> partial.ifBlank { "Listening…" }
                        VoiceManager.St.THINKING -> "Processing…"
                        VoiceManager.St.SPEAKING -> "Speaking… tap to interrupt"
                    },
                    color = Color(0xFFB9AED0),
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp)
                )
            }
        }

        // Dim scrim over right-side peek area when menu drawer is open
        AnimatedVisibility(
            visible = menuDrawerOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x78060314))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { menuDrawerOpen = false }
                    )
            )
        }

        // Partial-width sliding left glassmorphism Menu Drawer (leaves right background edge visible)
        AnimatedVisibility(
            visible = menuDrawerOpen,
            enter = slideInHorizontally(tween(220)) { -it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(180)) { -it } + fadeOut(tween(160))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                MayaMenuDrawerPanel(
                    nav = nav,
                    vm = vm,
                    onClose = { menuDrawerOpen = false },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 34.dp, bottom = 10.dp)
                        .fillMaxWidth(0.88f)
                        .widthIn(max = 380.dp)
                        .fillMaxHeight()
                )
            }
        }

        // Single Top Floating AI Capsule layered cleanly above both Home header and sliding drawer border
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .align(Alignment.TopCenter),
            contentAlignment = Alignment.Center
        ) {
            TopAiCapsuleWidget(
                st = st,
                level = level,
                error = err,
                onClick = { widgetDialog = true }
            )
        }
    }

    if (cityDialog) {
        var city by remember { mutableStateOf(configuredCity) }
        AlertDialog(
            onDismissRequest = { cityDialog = false },
            containerColor = p.card2,
            title = { Text("Weather city", color = p.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Body("Weather comes from Open-Meteo (free, no API key). Leave blank to hide the Home weather card.")
                    MField(city, { city = it }, "City, e.g. Dhaka")
                }
            },
            confirmButton = {
                TextButton({ vm.set("city", city.trim()); cityDialog = false }) { Text("Save") }
            },
            dismissButton = {
                TextButton({ cityDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (chooser) {
        Dialog({ chooser = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(28.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Customize Home & Quick Actions", color = MayaCyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Character & Environment", color = Color(0xFFB9AED0), fontSize = 13.sp)

                val bundled = listOf(
                    Triple("neon_room", "Neon Room", R.drawable.maya_bg_neon_room),
                    Triple("char_classic", "MAYA Classic", R.drawable.maya_char_classic),
                    Triple("char_holo", "MAYA Holo", R.drawable.maya_char_holo),
                    Triple("char_blazer", "MAYA Studio", R.drawable.maya_char_blazer)
                )
                bundled.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { (key, title, resId) ->
                            val sel = style == key
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0xFF160B32))
                                    .border(2.dp, if (sel) MayaCyan else p.border, RoundedCornerShape(18.dp))
                                    .clickable { vm.set("avatar_style", key); chooser = false }
                                    .padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Image(
                                    painterResource(resId),
                                    contentDescription = title,
                                    modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Text(title, color = if (sel) MayaCyan else Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                                if (sel) Text("✓ Active", color = MayaCyan, fontSize = 11.sp)
                            }
                        }
                    }
                }

                Text("Procedural Worlds", color = Color(0xFFB9AED0), fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Purple", "Neon Blue", "Pastel").forEachIndexed { i, n ->
                        val sel = style == i.toString()
                        PBtn(n, { vm.set("avatar_style", i.toString()); chooser = false }, Modifier.weight(1f), filled = sel)
                    }
                }

                PBtn("Choose Picture from Gallery", { pick.launch("image/*") }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Weather City", { chooser = false; cityDialog = true }, Modifier.weight(1f))
                    PBtn("Global Voice", { chooser = false; nav.navigate("globalvoice") }, Modifier.weight(1f), filled = true)
                }
            }
        }
    }

    if (widgetDialog) {
        AiWidgetControlDialog(
            st = st,
            level = level,
            partial = partial,
            lastReply = reply,
            error = err,
            accessState = access,
            trialRemainingSec = trialSec,
            onMicClick = onMic,
            onOpenConversation = { nav.navigate("conversation") },
            onOpenGlobalVoice = { nav.navigate("globalvoice") },
            onOpenSubscription = { widgetDialog = false; nav.navigate("subscription") },
            onDismiss = { widgetDialog = false }
        )
    }
}

@Composable
private fun Large3DMicButton(
    st: VoiceManager.St,
    level: Float,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "micRings")
    val pulse by inf.animateFloat(1f, 1.16f, infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pr")
    val outerPulse by inf.animateFloat(1.06f, 1.28f, infiniteRepeatable(tween(1350, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "opr")

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "micPress")

    val active = st == VoiceManager.St.LISTENING || st == VoiceManager.St.SPEAKING
    val ring1Scale = if (active) pulse + level * 0.16f else 1.04f
    val ring2Scale = if (active) outerPulse + level * 0.22f else 1.12f

    Box(modifier = modifier.scale(pressScale), contentAlignment = Alignment.Center) {
        // Outer animated blue ring
        Box(
            Modifier
                .size(size + 16.dp)
                .scale(ring2Scale)
                .clip(CircleShape)
                .border(1.3.dp, MayaNeonBlue.copy(alpha = if (active) 0.55f else 0.25f), CircleShape)
                .background(Brush.radialGradient(listOf(MayaElectricPurple.copy(alpha = if (active) 0.30f else 0.12f), Color.Transparent)))
        )
        // Inner animated cyan ring
        Box(
            Modifier
                .size(size + 8.dp)
                .scale(ring1Scale)
                .clip(CircleShape)
                .border(1.8.dp, MayaCyan.copy(alpha = if (active) 0.85f else 0.4f), CircleShape)
        )
        // 3D Glass Core Microphone Sphere
        Box(
            Modifier
                .size(size)
                .minimumInteractiveComponentSize()
                .shadow(16.dp, CircleShape, ambientColor = MayaCyan, spotColor = MayaElectricPurple)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF331B6E),
                            Color(0xFF1F1048),
                            Color(0xFF12082B)
                        )
                    )
                )
                .border(
                    width = 2.2.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            MayaCyan,
                            MayaNeonBlue,
                            MayaElectricPurple
                        )
                    ),
                    shape = CircleShape
                )
                .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            // 3D top specular highlight
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.6f)
                    .height(size * 0.24f)
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)))
            )
            when (st) {
                VoiceManager.St.THINKING -> CircularProgressIndicator(color = MayaCyan, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                VoiceManager.St.SPEAKING -> Icon(Icons.Filled.Stop, "Stop speaking", tint = Color.White, modifier = Modifier.size(30.dp))
                else -> Icon(Icons.Filled.Mic, "Tap to speak", tint = if (st == VoiceManager.St.LISTENING) MayaCyan else Color.White, modifier = Modifier.size(32.dp))
            }
        }
    }
}
