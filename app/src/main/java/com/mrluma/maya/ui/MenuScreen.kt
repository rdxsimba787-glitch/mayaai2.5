package com.mrluma.maya.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mrluma.maya.data.g

private data class MI(val title: String, val route: String, val icon: ImageVector, val tint: Color)

@Composable
private fun rememberMenuGroups(vm: MayaVM): List<Pair<String?, List<MI>>> {
    val acct by vm.userAccount.collectAsState()
    val adminUnlocked by vm.isAdminUnlocked.collectAsState()
    val accountItems = remember(acct?.uid, adminUnlocked) {
        listOf(
            MI("Profile", "profile", Icons.Filled.Person, Color(0xFF4BA3FF)),
            MI("Premium & Trial", "subscription", Icons.Filled.WorkspacePremium, MayaElectricPurple),
            MI("Account & Licence Key", "activate", Icons.Filled.VpnKey, MayaCyan),
            MI("Saved People", "people", Icons.Filled.Group, Color(0xFFB45CC8)),
            MI("Admin", "admin", Icons.Filled.AdminPanelSettings, Color(0xFFFF5CE0))
        )
    }
    return remember(accountItems) {
        listOf(
            null to accountItems,
            "ASSISTANT" to listOf(
                MI("Chat", "chats", Icons.Filled.ChatBubbleOutline, Color(0xFF4B7BEC)),
                MI("Conversation", "conversation", Icons.Filled.Mic, Color(0xFF7C5CFF)),
                MI("Camera Vision", "camera", Icons.Filled.CameraAlt, Color(0xFF1FB8A6)),
                MI("Reminders", "reminders", Icons.Filled.Notifications, Color(0xFFD9A441)),
                MI("Expenses", "expenses", Icons.Filled.CreditCard, Color(0xFF3DBE8B)),
                MI("Messages & Drafts", "messages", Icons.Filled.Message, Color(0xFF39B0FF)),
                MI("Memory", "memory", Icons.Filled.Memory, Color(0xFF9B7BFF))
            ),
            "AI & VOICE" to listOf(
                MI("AI Model", "aimodel", Icons.Filled.AutoAwesome, Color(0xFF9B6BFF)),
                MI("Voice Engine", "voiceengine", Icons.Filled.Mic, Color(0xFF3D8BFF)),
                MI("Voice Pack", "voicepack", Icons.Filled.GraphicEq, Color(0xFF8B5CF6)),
                MI("Language", "language", Icons.Filled.Language, Color(0xFF5A6CF0)),
                MI("API Key", "apikey", Icons.Filled.VpnKey, Color(0xFFC98A4B)),
                MI("Global Voice Assistant", "globalvoice", Icons.Filled.RecordVoiceOver, MayaCyan)
            ),
            "SETTINGS" to listOf(
                MI("Themes", "themes", Icons.Filled.Palette, Color(0xFFD35FA8)),
                MI("Preferences", "prefs", Icons.Filled.Tune, Color(0xFF5B7BD8)),
                MI("Smart Features", "smart", Icons.Filled.AutoAwesome, Color(0xFF8E5CE0)),
                MI("About Version", "about", Icons.Filled.Info, MayaNeonBlue)
            ),
            "CONTROL & SECURITY" to listOf(
                MI("Permissions", "permissions", Icons.Filled.VerifiedUser, Color(0xFF2FA88A)),
                MI("Automation", "automation", Icons.Filled.Bolt, Color(0xFF3D7BFF)),
                MI("Screen Scan", "scan", Icons.Filled.Fullscreen, Color(0xFF2BA7A0)),
                MI("Edge Glow", "glow", Icons.Filled.Star, Color(0xFFC9A04B)),
                MI("Floating Avatar", "floating", Icons.Filled.Layers, Color(0xFF7A6CF0))
            ),
            "DEVELOPER" to listOf(
                MI("Termux Integration", "termux", Icons.Filled.Terminal, Color(0xFF3FA37A)),
                MI("Code Builder", "code", Icons.Filled.Code, Color(0xFF4B8BEC)),
                MI("Website Builder", "website", Icons.Filled.Web, Color(0xFF9C6BF0)),
                MI("APK Builder", "apk", Icons.Filled.Android, Color(0xFF59B84B)),
                MI("Project History", "history", Icons.Filled.History, Color(0xFFB08A4B))
            )
        )
    }
}

/**
 * Partial-width left sliding glassmorphism drawer panel matching MAYA AI's floating HUD style.
 */
@Composable
fun MayaMenuDrawerPanel(
    nav: NavController,
    vm: MayaVM,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalPal.current
    val prefs by vm.prefs.collectAsState()
    val access by vm.accessState.collectAsState()
    val trialSec by vm.trialRemainingSec.collectAsState()
    val adminUnlocked by vm.isAdminUnlocked.collectAsState()
    val groups = rememberMenuGroups(vm)

    var showAdminPrompt by remember { mutableStateOf(false) }
    var adminPassInput by remember { mutableStateOf("") }
    var adminPassErr by remember { mutableStateOf<String?>(null) }

    val drawerShape = RoundedCornerShape(26.dp)
    val cardShape = RoundedCornerShape(22.dp)
    val drawerBg = if (p.name == "Maya Neon") {
        Brush.verticalGradient(listOf(Color(0xEB1B214B), Color(0xF012183A), Color(0xF50B1029)))
    } else {
        Brush.verticalGradient(listOf(p.card.copy(alpha = 0.94f), p.bg.copy(alpha = 0.96f)))
    }
    val innerCardColor = if (p.name == "Maya Neon") Color(0x52283269) else p.card2.copy(alpha = 0.65f)
    val innerBorderColor = if (p.name == "Maya Neon") Color(0x456E84DB) else p.border.copy(alpha = 0.65f)

    Column(
        modifier = modifier
            .shadow(22.dp, drawerShape, ambientColor = MayaNeonBlue.copy(0.45f), spotColor = MayaElectricPurple.copy(0.55f))
            .clip(drawerShape)
            .background(drawerBg)
            .border(
                width = 1.2.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        MayaCyan.copy(alpha = 0.65f),
                        MayaNeonBlue.copy(alpha = 0.42f),
                        MayaElectricPurple.copy(alpha = 0.55f)
                    )
                ),
                shape = drawerShape
            )
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        groups.forEach { (label, items) ->
            if (label != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, start = 4.dp, end = 4.dp)
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(13.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(p.accent)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        label,
                        color = p.sub,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(innerBorderColor.copy(alpha = 0.6f))
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(innerCardColor)
                    .border(1.dp, innerBorderColor, cardShape)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("menu_${m.route}")
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (m.route == "admin" && !adminUnlocked) {
                                    adminPassInput = ""
                                    adminPassErr = null
                                    showAdminPrompt = true
                                } else {
                                    nav.navigate(m.route)
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(m.tint.copy(alpha = 0.22f))
                                .border(1.dp, m.tint.copy(alpha = 0.55f), RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                m.icon,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.95f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            m.title,
                            color = p.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color(0xFF8C9EFF).copy(alpha = 0.78f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Compact bottom status & close row
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${prefs.g("ai_name", "MAYA AI")} · V2.5",
                    color = p.sub,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    formatAccessSummary(access, trialSec),
                    color = MayaCyan,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onClose) {
                Text("Close", color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showAdminPrompt) {
        AlertDialog(
            onDismissRequest = { showAdminPrompt = false },
            containerColor = p.card2,
            title = { Text("Admin Access", color = p.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Body("Enter the Admin password to open Admin Controls.")
                    MField(
                        value = adminPassInput,
                        onChange = { adminPassInput = it; adminPassErr = null },
                        label = "Admin Password",
                        modifier = Modifier.fillMaxWidth().testTag("menu_admin_password_input"),
                        password = true
                    )
                    adminPassErr?.let { err ->
                        Text(err, color = Red, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (vm.unlockAdmin(adminPassInput)) {
                            adminPassInput = ""
                            adminPassErr = null
                            showAdminPrompt = false
                            nav.navigate("admin")
                        } else {
                            adminPassErr = "Incorrect password."
                        }
                    },
                    modifier = Modifier.testTag("menu_admin_unlock_btn")
                ) { Text("Unlock", color = MayaCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showAdminPrompt = false; adminPassInput = "" }) {
                    Text("Cancel", color = p.sub)
                }
            }
        )
    }
}

@Composable
fun MenuScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(p.bg2, p.bg)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            TopBar(nav)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.TopStart
            ) {
                MayaMenuDrawerPanel(
                    nav = nav,
                    vm = vm,
                    onClose = { nav.popBackStack() },
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .widthIn(max = 420.dp)
                        .fillMaxHeight()
                )
            }
        }
    }
}
