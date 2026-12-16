package com.mrluma.maya.ui

import androidx.compose.animation.core.*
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mrluma.maya.data.AccessState
import com.mrluma.maya.voice.VoiceManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class AiWidgetVisualState {
    IDLE, LISTENING, THINKING, SPEAKING, ERROR
}

fun resolveWidgetState(st: VoiceManager.St, error: String?): AiWidgetVisualState = when {
    st == VoiceManager.St.LISTENING -> AiWidgetVisualState.LISTENING
    st == VoiceManager.St.THINKING -> AiWidgetVisualState.THINKING
    st == VoiceManager.St.SPEAKING -> AiWidgetVisualState.SPEAKING
    !error.isNullOrBlank() -> AiWidgetVisualState.ERROR
    else -> AiWidgetVisualState.IDLE
}

private val PinkGlow = Color(0xFFFF5CE0)
private val SoftPink = Color(0xFFFF88B9)

/**
 * Top Floating Animated AI Capsule Widget inspired by futuristic glassmorphism HUDs
 * with original MAYA AI mascot & real-time VoiceManager state animations.
 */
@Composable
fun TopAiCapsuleWidget(
    st: VoiceManager.St,
    level: Float,
    error: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visualState = remember(st, error) { resolveWidgetState(st, error) }
    val inf = rememberInfiniteTransition(label = "topAiCapsule")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "phase"
    )
    val fastPhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(720, easing = LinearEasing)),
        label = "fastPhase"
    )
    val blinkClock by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing)),
        label = "blink"
    )
    val bob by inf.animateFloat(
        initialValue = -2.2f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "mascotBob"
    )

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "capsulePress"
    )

    val borderBrush = when (visualState) {
        AiWidgetVisualState.ERROR -> Brush.horizontalGradient(listOf(Red, Gold, Red))
        AiWidgetVisualState.LISTENING -> Brush.horizontalGradient(listOf(MayaCyan, PinkGlow, MayaNeonBlue))
        AiWidgetVisualState.SPEAKING -> Brush.horizontalGradient(listOf(PinkGlow, MayaCyan, MayaElectricPurple))
        AiWidgetVisualState.THINKING -> Brush.horizontalGradient(listOf(MayaElectricPurple, MayaCyan, PinkGlow))
        AiWidgetVisualState.IDLE -> Brush.horizontalGradient(listOf(PinkGlow, MayaElectricPurple, MayaCyan))
    }

    val glowTint = when (visualState) {
        AiWidgetVisualState.ERROR -> Red
        AiWidgetVisualState.LISTENING -> MayaCyan
        AiWidgetVisualState.SPEAKING -> PinkGlow
        else -> MayaElectricPurple
    }

    Box(
        modifier = modifier
            .scale(scale)
            .widthIn(min = 196.dp, max = 234.dp)
            .height(48.dp)
            .minimumInteractiveComponentSize()
            .drawBehind {
                drawRoundRect(
                    brush = Brush.radialGradient(
                        listOf(glowTint.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = (size.maxDimension * 0.65f).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
            .shadow(14.dp, RoundedCornerShape(50), ambientColor = glowTint, spotColor = MayaCyan)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xDC16092F), Color(0xE8210E44), Color(0xDC120729))
                )
            )
            .border(1.6.dp, borderBrush, RoundedCornerShape(50))
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("top_ai_widget"),
        contentAlignment = Alignment.Center
    ) {
        // Inner specular glass highlight
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.75f)
                .height(10.dp)
                .padding(top = 2.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)))
        )

        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // LEFT: Animated Audio Waveform
            Canvas(
                modifier = Modifier
                    .width(54.dp)
                    .height(28.dp)
            ) {
                val barCount = 7
                val bw = size.width / (barCount * 1.85f)
                val gap = bw * 0.85f
                for (i in 0 until barCount) {
                    val env = sin(PI * (i + 0.5) / barCount).toFloat().coerceAtLeast(0.35f)
                    val amp = when (visualState) {
                        AiWidgetVisualState.IDLE -> 0.22f + 0.16f * abs(sin(phase + i * 0.7f))
                        AiWidgetVisualState.LISTENING -> (0.28f + 0.72f * level.coerceIn(0.08f, 1f)) * abs(sin(fastPhase + i * 0.8f)).coerceAtLeast(0.35f)
                        AiWidgetVisualState.THINKING -> {
                            val scan = abs(cos(phase * 1.5f - i * 0.55f))
                            0.25f + 0.65f * scan
                        }
                        AiWidgetVisualState.SPEAKING -> 0.35f + 0.65f * abs(sin(fastPhase * 1.35f + i * 0.9f))
                        AiWidgetVisualState.ERROR -> 0.16f + 0.06f * abs(sin(phase + i))
                    }
                    val bh = (size.height * amp * env).coerceIn(size.height * 0.18f, size.height)
                    val col = when (visualState) {
                        AiWidgetVisualState.ERROR -> Brush.verticalGradient(listOf(Gold, Red))
                        else -> Brush.verticalGradient(listOf(PinkGlow, MayaCyan, MayaElectricPurple))
                    }
                    drawRoundRect(
                        brush = col,
                        topLeft = Offset(i * (bw + gap), (size.height - bh) / 2f),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(bw / 2f, bw / 2f)
                    )
                }
            }

            // CENTER: Two Animated AI Eyes + Blush + Animated Mouth + Decorative Sparkles
            Canvas(
                modifier = Modifier
                    .width(86.dp)
                    .height(34.dp)
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val blinkScale = if (visualState == AiWidgetVisualState.IDLE && blinkClock > 0.92f) 0.14f else 1f
                val eyeShiftX = if (visualState == AiWidgetVisualState.THINKING) cos(phase * 1.3f) * 3.5f else 0f
                val eyeHeight = when (visualState) {
                    AiWidgetVisualState.LISTENING -> 8.2.dp.toPx()
                    AiWidgetVisualState.ERROR -> 5.dp.toPx()
                    else -> 7.2.dp.toPx()
                } * blinkScale
                val eyeWidth = 6.2.dp.toPx()

                // Blush marks
                val blushColor = SoftPink.copy(alpha = if (visualState == AiWidgetVisualState.SPEAKING) 0.55f else 0.35f)
                drawOval(blushColor, Offset(cx - 29.dp.toPx(), cy + 2.dp.toPx()), Size(8.dp.toPx(), 4.5.dp.toPx()))
                drawOval(blushColor, Offset(cx + 21.dp.toPx(), cy + 2.dp.toPx()), Size(8.dp.toPx(), 4.5.dp.toPx()))

                // Eyes
                for (dir in listOf(-1f, 1f)) {
                    val ex = cx + dir * 18.dp.toPx()
                    val ey = cy - 2.dp.toPx()
                    drawOval(
                        color = Color(0xFF0A0418),
                        topLeft = Offset(ex - eyeWidth, ey - eyeHeight),
                        size = Size(eyeWidth * 2f, (eyeHeight * 2f).coerceAtLeast(2.dp.toPx()))
                    )
                    drawOval(
                        color = when (visualState) {
                            AiWidgetVisualState.LISTENING -> MayaCyan
                            AiWidgetVisualState.ERROR -> Gold
                            else -> Color.White.copy(alpha = 0.88f)
                        },
                        topLeft = Offset(ex - eyeWidth, ey - eyeHeight),
                        size = Size(eyeWidth * 2f, (eyeHeight * 2f).coerceAtLeast(2.dp.toPx())),
                        style = Stroke(1.3.dp.toPx())
                    )
                    if (blinkScale > 0.4f) {
                        // Eye sparkle highlights
                        drawCircle(
                            color = Color.White,
                            radius = 1.9.dp.toPx(),
                            center = Offset(ex - 1.8.dp.toPx() + eyeShiftX, ey - 2.4.dp.toPx())
                        )
                        drawCircle(
                            color = if (visualState == AiWidgetVisualState.LISTENING) MayaCyan else PinkGlow.copy(alpha = 0.85f),
                            radius = 1.0.dp.toPx(),
                            center = Offset(ex + 2.0.dp.toPx() + eyeShiftX, ey + 2.0.dp.toPx())
                        )
                    }
                }

                // Animated Mouth
                val mouthColor = if (visualState == AiWidgetVisualState.ERROR) Gold else SoftPink
                when (visualState) {
                    AiWidgetVisualState.SPEAKING -> {
                        val openH = (3.2.dp.toPx() + 4.8.dp.toPx() * abs(sin(fastPhase * 1.7f))).coerceAtLeast(2.2.dp.toPx())
                        drawOval(
                            color = mouthColor,
                            topLeft = Offset(cx - 4.5.dp.toPx(), cy + 3.dp.toPx() - openH / 2f),
                            size = Size(9.dp.toPx(), openH)
                        )
                    }
                    AiWidgetVisualState.LISTENING -> {
                        val listenOpen = 2.6.dp.toPx() + level * 3.2.dp.toPx()
                        drawOval(
                            color = MayaCyan,
                            topLeft = Offset(cx - 3.6.dp.toPx(), cy + 3.dp.toPx() - listenOpen / 2f),
                            size = Size(7.2.dp.toPx(), listenOpen)
                        )
                    }
                    AiWidgetVisualState.THINKING -> {
                        drawCircle(
                            color = MayaCyan.copy(alpha = 0.85f),
                            radius = 2.2.dp.toPx(),
                            center = Offset(cx + cos(phase) * 1.5.dp.toPx(), cy + 4.dp.toPx())
                        )
                    }
                    AiWidgetVisualState.ERROR -> {
                        drawArc(
                            color = Red,
                            startAngle = 200f,
                            sweepAngle = 140f,
                            useCenter = false,
                            topLeft = Offset(cx - 4.5.dp.toPx(), cy + 2.5.dp.toPx()),
                            size = Size(9.dp.toPx(), 4.5.dp.toPx()),
                            style = Stroke(1.6.dp.toPx())
                        )
                    }
                    AiWidgetVisualState.IDLE -> {
                        drawRoundRect(
                            color = mouthColor,
                            topLeft = Offset(cx - 4.dp.toPx(), cy + 2.5.dp.toPx()),
                            size = Size(8.dp.toPx(), 3.dp.toPx()),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                        )
                    }
                }

                // Tiny decorative glowing sparkles
                val spAlpha = 0.45f + 0.45f * abs(sin(phase))
                drawCircle(PinkGlow.copy(alpha = spAlpha), 1.3.dp.toPx(), Offset(6.dp.toPx(), 5.dp.toPx()))
                drawCircle(MayaCyan.copy(alpha = 1f - spAlpha * 0.4f), 1.1.dp.toPx(), Offset(size.width - 7.dp.toPx(), 7.dp.toPx()))
            }

            // RIGHT: Original Cute 3D Chibi MAYA AI Mascot
            Canvas(
                modifier = Modifier
                    .size(44.dp)
                    .offset(y = (if (visualState == AiWidgetVisualState.LISTENING) bob * (1f + level) else bob).dp)
            ) {
                drawCuteMayaMascot(visualState, phase, fastPhase, blinkClock)
            }
        }
    }
}

private fun DrawScope.drawCuteMayaMascot(
    st: AiWidgetVisualState,
    phase: Float,
    fastPhase: Float,
    blinkClock: Float
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.52f
    val cy = h * 0.44f

    // Soft aura glow behind mascot
    drawCircle(
        brush = Brush.radialGradient(
            listOf(
                if (st == AiWidgetVisualState.LISTENING) MayaCyan.copy(alpha = 0.45f)
                else PinkGlow.copy(alpha = 0.38f),
                Color.Transparent
            ),
            center = Offset(cx, cy),
            radius = (w * 0.52f).coerceAtLeast(1f)
        ),
        radius = w * 0.52f,
        center = Offset(cx, cy)
    )

    // Back twin-tail lavender-purple hair
    val hairBrush = Brush.verticalGradient(listOf(Color(0xFFF6C3FF), Color(0xFFC47BFF)))
    drawOval(hairBrush, Offset(cx - w * 0.36f, cy - h * 0.1f), Size(w * 0.22f, h * 0.42f))
    drawOval(hairBrush, Offset(cx + w * 0.14f, cy - h * 0.1f), Size(w * 0.22f, h * 0.42f))

    // Cute tiny body / dress
    val dressPath = Path().apply {
        moveTo(cx - w * 0.16f, cy + h * 0.16f)
        lineTo(cx + w * 0.16f, cy + h * 0.16f)
        lineTo(cx + w * 0.24f, h * 0.94f)
        lineTo(cx - w * 0.24f, h * 0.94f)
        close()
    }
    drawPath(dressPath, Brush.verticalGradient(listOf(MayaElectricPurple, MayaNeonBlue)))

    // Cute 3D round chibi head
    val skin = Brush.radialGradient(
        listOf(Color(0xFFFFEFE8), Color(0xFFFFD5C8)),
        center = Offset(cx - w * 0.05f, cy - h * 0.06f),
        radius = (w * 0.34f).coerceAtLeast(1f)
    )
    drawCircle(skin, radius = w * 0.27f, center = Offset(cx, cy))

    // Hair bangs + pastel highlight
    drawArc(
        brush = hairBrush,
        startAngle = 175f,
        sweepAngle = 190f,
        useCenter = true,
        topLeft = Offset(cx - w * 0.29f, cy - h * 0.31f),
        size = Size(w * 0.58f, h * 0.42f)
    )

    // Futuristic neon bow / headset accent on top right
    drawOval(
        color = PinkGlow,
        topLeft = Offset(cx + w * 0.06f, cy - h * 0.33f),
        size = Size(w * 0.17f, h * 0.11f)
    )
    drawCircle(
        color = MayaCyan,
        radius = w * 0.04f,
        center = Offset(cx + w * 0.14f, cy - h * 0.27f)
    )

    // Mascot eyes + blush + smile
    val eyeOpen = if (st == AiWidgetVisualState.IDLE && blinkClock > 0.92f) 0.2f else 1f
    drawCircle(Color(0xFF3E187A), radius = w * 0.048f * eyeOpen.coerceAtLeast(0.35f), center = Offset(cx - w * 0.09f, cy + h * 0.02f))
    drawCircle(Color(0xFF3E187A), radius = w * 0.048f * eyeOpen.coerceAtLeast(0.35f), center = Offset(cx + w * 0.09f, cy + h * 0.02f))
    if (eyeOpen > 0.5f) {
        drawCircle(Color.White, radius = w * 0.018f, center = Offset(cx - w * 0.105f, cy + h * 0.004f))
        drawCircle(Color.White, radius = w * 0.018f, center = Offset(cx + w * 0.075f, cy + h * 0.004f))
    }

    drawCircle(SoftPink.copy(alpha = 0.5f), radius = w * 0.036f, center = Offset(cx - w * 0.14f, cy + h * 0.09f))
    drawCircle(SoftPink.copy(alpha = 0.5f), radius = w * 0.036f, center = Offset(cx + w * 0.14f, cy + h * 0.09f))

    if (st == AiWidgetVisualState.SPEAKING) {
        val mh = w * (0.04f + 0.04f * abs(sin(fastPhase * 1.7f)))
        drawOval(Color(0xFFD9407C), Offset(cx - w * 0.04f, cy + h * 0.10f), Size(w * 0.08f, mh))
    } else {
        drawArc(
            color = Color(0xFFD9407C),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.045f, cy + h * 0.085f),
            size = Size(w * 0.09f, w * 0.05f),
            style = Stroke(1.3.dp.toPx())
        )
    }

    // Floating tiny glowing sparkle near mascot
    val spAlpha = 0.45f + 0.5f * abs(sin(phase + 1f))
    drawCircle(MayaCyan.copy(alpha = spAlpha), radius = w * 0.032f, center = Offset(w * 0.14f, h * 0.18f))
    drawCircle(PinkGlow.copy(alpha = spAlpha), radius = w * 0.028f, center = Offset(w * 0.88f, h * 0.25f))
}

/** Control sheet shown when tapping the Top Animated AI Widget. */
@Composable
fun AiWidgetControlDialog(
    st: VoiceManager.St,
    level: Float,
    partial: String,
    lastReply: String,
    error: String?,
    accessState: AccessState,
    trialRemainingSec: Long?,
    onMicClick: () -> Unit,
    onOpenConversation: () -> Unit,
    onOpenGlobalVoice: () -> Unit,
    onOpenSubscription: () -> Unit,
    onDismiss: () -> Unit
) {
    val visualState = resolveWidgetState(st, error)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .glass(28.dp)
                .padding(18.dp)
                .testTag("ai_widget_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopAiCapsuleWidget(st = st, level = level, error = error, onClick = onMicClick)

            Text(
                when (visualState) {
                    AiWidgetVisualState.IDLE -> "MAYA AI Ready"
                    AiWidgetVisualState.LISTENING -> "Listening to your voice…"
                    AiWidgetVisualState.THINKING -> "Thinking with Gemini…"
                    AiWidgetVisualState.SPEAKING -> "Speaking aloud…"
                    AiWidgetVisualState.ERROR -> "Attention Needed"
                },
                color = when (visualState) {
                    AiWidgetVisualState.ERROR -> Gold
                    AiWidgetVisualState.LISTENING -> MayaCyan
                    AiWidgetVisualState.SPEAKING -> PinkGlow
                    else -> Color.White
                },
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            // Live status or transcript
            val detail = when {
                !error.isNullOrBlank() -> error
                st == VoiceManager.St.LISTENING && partial.isNotBlank() -> "\"$partial\""
                lastReply.isNotBlank() -> lastReply
                else -> "Tap Start Voice below to ask MAYA AI in বাংলা, English, or Banglish."
            }
            Text(
                detail,
                color = Color(0xFFB9AED0),
                fontSize = 13.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )

            // Access / Trial indicator
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x8812082B))
                    .border(1.dp, MayaNeonBlue.copy(0.45f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenSubscription)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when (accessState) {
                        is AccessState.PremiumActive -> Icons.Filled.WorkspacePremium
                        is AccessState.Locked -> Icons.Filled.Lock
                        else -> Icons.Filled.Timer
                    },
                    contentDescription = null,
                    tint = if (accessState is AccessState.Locked) Gold else MayaCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    formatAccessSummary(accessState, trialRemainingSec),
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text("Plans →", color = MayaCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            PBtn(
                text = when (st) {
                    VoiceManager.St.LISTENING -> "Stop Listening"
                    VoiceManager.St.SPEAKING -> "Stop Speaking"
                    VoiceManager.St.THINKING -> "Cancel AI Request"
                    VoiceManager.St.IDLE -> "Start Voice Assistant"
                },
                onClick = onMicClick,
                modifier = Modifier.fillMaxWidth().testTag("widget_dialog_mic_btn"),
                color = if (st == VoiceManager.St.IDLE) MayaCyan else Red,
                filled = true
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("Conversation", { onDismiss(); onOpenConversation() }, Modifier.weight(1f))
                PBtn("Global Voice", { onDismiss(); onOpenGlobalVoice() }, Modifier.weight(1f))
            }

            TextButton(onClick = onDismiss) {
                Text("Close", color = Color(0xFFB9AED0))
            }
        }
    }
}

fun formatCountdown(sec: Long?): String {
    val s = (sec ?: 0L).coerceAtLeast(0L)
    val m = s / 60L
    val rem = s % 60L
    return "%02d:%02d".format(java.util.Locale.US, m, rem)
}

fun formatAccessSummary(access: AccessState, trialSec: Long?): String = when (access) {
    is AccessState.PremiumActive -> "Premium Active · ${access.licenceName.ifBlank { "Licensed" }}"
    is AccessState.TrialActive -> if (access.trialStarted) {
        "Free Trial: ${formatCountdown(trialSec ?: (access.remainingMs / 1000L))} remaining"
    } else {
        "Free Trial: ${access.durationMinutes}m ready on first AI use"
    }
    is AccessState.Locked -> if (access.offlineBlocked) "Internet required to verify trial/licence" else "Free Trial Expired · Upgrade to Premium"
    AccessState.Unverified -> "Checking trial & licence status…"
}
