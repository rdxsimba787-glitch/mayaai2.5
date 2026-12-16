package com.mrluma.maya.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GraphicEq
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController

data class Pal(
    val name: String,
    val desc: String,
    val bg: Color,
    val bg2: Color,
    val card: Color,
    val card2: Color,
    val border: Color,
    val accent: Color,
    val accent2: Color,
    val accent3: Color,
    val text: Color = Color(0xFFFFFFFF),
    val sub: Color = Color(0xFFB9AED0)
)

val MayaNeonBlue = Color(0xFF269BFF)
val MayaElectricPurple = Color(0xFF8B35FF)
val MayaCyan = Color(0xFF00C8FF)
val MayaMainBg = Color(0xFF12082B)
val MayaSecBg = Color(0xFF180D35)
val MayaDarkPanel = Color(0xFF21113F)

val Pals = listOf(
    Pal(
        name = "Maya Neon",
        desc = "Signature futuristic neon purple & blue glassmorphism",
        bg = MayaMainBg,
        bg2 = MayaSecBg,
        card = MayaDarkPanel,
        card2 = Color(0xFF170B33),
        border = Color(0xFF3E2978),
        accent = MayaCyan,
        accent2 = MayaElectricPurple,
        accent3 = MayaNeonBlue,
        text = Color(0xFFFFFFFF),
        sub = Color(0xFFB9AED0)
    ),
    Pal("Aurora Galaxy", "Deep violet night with electric blue glow", Color(0xFF070A24), Color(0xFF3A22A0), Color(0xFF262B6E), Color(0xFF141A4A), Color(0xFF4A4FB0), Color(0xFF38B6FF), Color(0xFF7C5CFF), Color(0xFFD08CFF)),
    Pal("Midnight Blue", "Deep navy with neon blue", Color(0xFF030814), Color(0xFF1B1D5E), Color(0xFF16204F), Color(0xFF0B1235), Color(0xFF2B3C8C), Color(0xFF38B6FF), Color(0xFF3D6BFF), Color(0xFF8B6CFF)),
    Pal("Rose Blossom", "Deep plum with soft pink and violet glow", Color(0xFF16040F), Color(0xFF4A1450), Color(0xFF3A1244), Color(0xFF240A2E), Color(0xFF7A2E78), Color(0xFFFF6CB6), Color(0xFFD94CC0), Color(0xFFB88CFF)),
    Pal("Emerald Night", "Dark forest green with fresh mint accents", Color(0xFF03120D), Color(0xFF0E3A33), Color(0xFF0F3A30), Color(0xFF082219), Color(0xFF1F6B55), Color(0xFF2EE6B8), Color(0xFF1DB98A), Color(0xFF8CF0C8))
)

val LocalPal = compositionLocalOf { Pals[0] }
val Gold = Color(0xFFE8B96A)
val Green = Color(0xFF5BE3A0)
val Red = Color(0xFFFF6B6B)

@Composable
fun Modifier.glass(r: Dp = 26.dp): Modifier {
    val p = LocalPal.current
    val s = RoundedCornerShape(r)
    return this
        .shadow(10.dp, s, ambientColor = p.accent3.copy(alpha = 0.25f), spotColor = p.accent2.copy(alpha = 0.35f))
        .clip(s)
        .background(Brush.verticalGradient(listOf(p.card.copy(alpha = 0.9f), p.card2.copy(alpha = 0.92f))))
        .border(
            1.dp,
            Brush.verticalGradient(listOf(p.accent.copy(alpha = 0.45f), p.border.copy(alpha = 0.6f))),
            s
        )
}

@Composable
fun rememberOnline(): State<Boolean> {
    val ctx = LocalContext.current
    val s = remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        s.value = cm.activeNetwork != null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { s.value = true }
            override fun onLost(network: Network) { s.value = cm.activeNetwork != null }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }
    return s
}

/** 3D Glassmorphism Neon Button with outer glow, inner reflection, deep shadow, cyan icon, and press spring. */
@Composable
fun Neon3DIconBtn(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    tint: Color = MayaCyan,
    round: Boolean = true,
    glowColor: Color = MayaNeonBlue
) {
    val p = LocalPal.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "btnScale"
    )
    val shape = if (round) CircleShape else RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .size(size)
            .minimumInteractiveComponentSize()
            .scale(scale)
            .drawBehind {
                val r = if (round) this.size.minDimension / 2f else 18.dp.toPx()
                drawRoundRect(
                    brush = Brush.radialGradient(
                        listOf(glowColor.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(this.size.width / 2f, this.size.height / 2f),
                        radius = (this.size.maxDimension * 0.72f).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius(r, r)
                )
            }
            .shadow(14.dp, shape, ambientColor = glowColor, spotColor = glowColor)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xD92B1858), Color(0xEB150B30))
                )
            )
            .border(
                width = 1.6.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.55f), glowColor, p.accent2.copy(alpha = 0.8f))
                ),
                shape = shape
            )
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // Subtle inner top reflection highlight
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.65f)
                .height(size * 0.22f)
                .padding(top = 3.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)))
        )
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size * 0.46f))
    }
}

@Composable
fun IconBtn(icon: ImageVector, onClick: () -> Unit, size: Dp = 48.dp, tint: Color? = null, round: Boolean = false, contentDescription: String = "") {
    val p = LocalPal.current
    Neon3DIconBtn(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        size = size,
        tint = tint ?: p.accent,
        round = round,
        glowColor = p.accent3
    )
}

@Composable
fun StatusPill() {
    val p = LocalPal.current
    val online by rememberOnline()
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(p.card2.copy(alpha = 0.9f))
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (online) Green else p.sub))
        Spacer(Modifier.width(8.dp))
        Text(if (online) "ONLINE" else "OFFLINE", color = p.sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
    }
}

@Composable
fun TopBar(nav: NavController) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconBtn(Icons.AutoMirrored.Filled.ArrowBack, { nav.popBackStack() }, contentDescription = "Back", modifier = Modifier)
        StatusPill()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBtn(Icons.Filled.GraphicEq, { nav.navigate("conversation") }, round = true, contentDescription = "Voice conversation")
            IconBtn(Icons.Filled.Bolt, { nav.navigate("automation") }, round = true, contentDescription = "Automation")
        }
    }
}

@Composable
private fun IconBtn(icon: ImageVector, onClick: () -> Unit, contentDescription: String, modifier: Modifier) {
    IconBtn(icon = icon, onClick = onClick, size = 48.dp, round = false, contentDescription = contentDescription)
}

@Composable
fun Page(nav: NavController, title: String, subtitle: String, icon: ImageVector, tint: Color, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPal.current
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bg2, p.bg)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(nav)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .glass(28.dp)
                        .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.28f), Color.Transparent)))
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = 0.5f)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(title, color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(subtitle, color = p.sub, fontSize = 14.sp)
                    }
                }
                content()
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
fun MCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPal.current
    Column(Modifier.fillMaxWidth().glass().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) Text(title, color = p.accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
fun Body(text: String, color: Color? = null) {
    Text(text, color = color ?: LocalPal.current.sub, fontSize = 14.sp, lineHeight = 21.sp)
}

@Composable
fun PBtn(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
    enabled: Boolean = true,
    filled: Boolean = false
) {
    val p = LocalPal.current
    val c = (color ?: p.accent).let { if (enabled) it else it.copy(alpha = 0.35f) }
    val s = RoundedCornerShape(50)
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .shadow(if (filled && enabled) 8.dp else 0.dp, s, ambientColor = c, spotColor = c)
            .clip(s)
            .background(
                if (filled) Brush.horizontalGradient(listOf(c, p.accent3.copy(alpha = if (enabled) 0.9f else 0.35f)))
                else Brush.horizontalGradient(listOf(c.copy(alpha = 0.14f), c.copy(alpha = 0.08f)))
            )
            .border(1.dp, c, s)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (filled) Color(0xFF060B22) else c, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, sub: String? = null) {
    val p = LocalPal.current
    Row(Modifier.fillMaxWidth().minimumInteractiveComponentSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = p.sub, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked,
            onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.accent2,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = p.bg,
                uncheckedThumbColor = p.sub
            )
        )
    }
}

@Composable
fun MField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    minLines: Int = 1
) {
    val p = LocalPal.current
    OutlinedTextField(
        value,
        onChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.text,
            unfocusedTextColor = p.text,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.border,
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.sub,
            cursorColor = p.accent
        )
    )
}

@Composable
fun MSlider(value: Float, onDone: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, label: (Float) -> String) {
    val p = LocalPal.current
    var v by remember(value) { mutableFloatStateOf(value) }
    Text(label(v), color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Slider(
        v,
        { v = it },
        valueRange = range,
        onValueChangeFinished = { onDone(v) },
        colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.card2)
    )
}

@Composable
fun ChoiceRow(title: String, sub: String? = null, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPal.current
    Row(
        Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) p.accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) p.accent else p.border.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) p.text else p.sub, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (sub != null) Text(sub, color = p.sub, fontSize = 12.sp)
        }
        if (selected) Text("✓", color = p.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}
