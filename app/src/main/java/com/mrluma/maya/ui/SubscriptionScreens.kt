package com.mrluma.maya.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import com.mrluma.maya.data.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private fun buildSupportUri(baseUrl: String, message: String, isWhatsApp: Boolean): Uri {
    val trimmed = baseUrl.trim()
    if (!isWhatsApp) return Uri.parse(trimmed)
    val encoded = Uri.encode(message)
    return if (trimmed.contains("text=")) {
        Uri.parse(trimmed)
    } else if (trimmed.contains("?")) {
        Uri.parse("$trimmed&text=$encoded")
    } else {
        Uri.parse("$trimmed?text=$encoded")
    }
}

private fun openSupportUrl(ctx: Context, url: String, message: String, isWhatsApp: Boolean, channelLabel: String) {
    val clean = url.trim()
    if (clean.isBlank() || (!clean.startsWith("https://") && !clean.startsWith("http://"))) {
        toast(ctx, "$channelLabel support link has not been configured by Admin yet.")
        return
    }
    copyText(ctx, message)
    val intent = Intent(Intent.ACTION_VIEW, buildSupportUri(clean, message, isWhatsApp))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }
        .onFailure { toast(ctx, "Could not open $channelLabel link.") }
}

fun launchApkInstall(ctx: Context, apkFile: File): Boolean {
    if (!apkFile.exists()) {
        toast(ctx, "APK file is missing.")
        return false
    }
    if (!ctx.packageManager.canRequestPackageInstalls()) {
        toast(ctx, "Allow 'Install unknown apps' for MAYA AI, then tap Install.")
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${ctx.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(settingsIntent) }
        return false
    }
    val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apkFile)
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        ctx.startActivity(installIntent)
        true
    }.getOrElse { e ->
        toast(ctx, "Could not open APK installer: ${e.message}")
        false
    }
}

@Composable
fun SubscriptionScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val access by vm.accessState.collectAsState()
    val trialSec by vm.trialRemainingSec.collectAsState()
    val cfg by vm.appConfig.collectAsState()
    val acct by vm.userAccount.collectAsState()
    val checking by vm.checkingAccess.collectAsState()

    var selectedPlan by remember { mutableStateOf<PlanOption?>(null) }
    var showPaymentDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.reloadAppConfig()
    }

    Page(nav, "Premium & Trial", "Unlock unlimited MAYA AI voice & chat", Icons.Filled.WorkspacePremium, MayaElectricPurple) {
        MCard("Your Access Status") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            when (access) {
                                is AccessState.PremiumActive -> Green.copy(0.2f)
                                is AccessState.Locked -> Red.copy(0.2f)
                                else -> MayaCyan.copy(0.2f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        when (access) {
                            is AccessState.PremiumActive -> Icons.Filled.Verified
                            is AccessState.Locked -> Icons.Filled.Lock
                            else -> Icons.Filled.Timer
                        },
                        contentDescription = null,
                        tint = when (access) {
                            is AccessState.PremiumActive -> Green
                            is AccessState.Locked -> Red
                            else -> MayaCyan
                        }
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        formatAccessSummary(access, trialSec),
                        color = p.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    when (val st = access) {
                        is AccessState.PremiumActive -> Body("Expires: ${fmtDate(st.expiresAtMs)} · Account: ${st.email}", Green)
                        is AccessState.TrialActive -> Body("Trial is verified by server clock. Your chats, memory, and settings stay saved after expiry.")
                        is AccessState.Locked -> Body(st.reason, Gold)
                        AccessState.Unverified -> Body("Verifying status with server…")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn(
                    if (checking) "Checking…" else "Refresh Status",
                    { scope.launch { vm.refreshBootstrapState(startTrial = false) } },
                    Modifier.weight(1f).testTag("refresh_access_btn"),
                    enabled = !checking
                )
                PBtn(
                    if (acct == null) "Log In / Activate" else "Account & Licence",
                    { nav.navigate("activate") },
                    Modifier.weight(1f).testTag("open_activate_screen"),
                    filled = true
                )
            }
        }

        MCard("Premium Licence Plans") {
            Body("Choose a plan below to purchase your MAYA AI Premium Licence key:")
            PREMIUM_PLANS.forEach { plan ->
                val isSelected = selectedPlan?.id == plan.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .shadow(if (isSelected) 10.dp else 0.dp, RoundedCornerShape(20.dp), ambientColor = MayaCyan, spotColor = MayaElectricPurple)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isSelected) Brush.horizontalGradient(listOf(MayaElectricPurple.copy(0.28f), MayaNeonBlue.copy(0.22f)))
                            else Brush.horizontalGradient(listOf(p.card2, p.card2))
                        )
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) MayaCyan else p.border, RoundedCornerShape(20.dp))
                        .clickable { selectedPlan = plan }
                        .padding(14.dp)
                        .testTag("plan_${plan.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(plan.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            if (plan.highlightTag.isNotBlank()) {
                                Text(
                                    plan.highlightTag,
                                    color = Color(0xFF060B22),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(MayaCyan)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text("Duration: ${plan.durationLabel}", color = p.sub, fontSize = 13.sp)
                    }
                    Text(
                        plan.priceBdt,
                        color = if (isSelected) MayaCyan else Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            PBtn(
                text = selectedPlan?.let { "Buy ${it.name} (${it.priceBdt})" } ?: "Select a Plan to Buy",
                onClick = { if (selectedPlan != null) showPaymentDialog = true },
                modifier = Modifier.fillMaxWidth().testTag("buy_plan_button"),
                enabled = selectedPlan != null,
                filled = true
            )
        }

        MCard("Payment Methods") {
            Body(cfg.paymentInstructions)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x6612082B))
                    .border(1.dp, p.border, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.CreditCard, contentDescription = null, tint = Gold)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Auto Payment — Coming Soon", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Body("Instant online gateway checkout will arrive in a future update. Use Normal Payment (WhatsApp / Telegram) now.")
                }
            }
        }
    }

    if (showPaymentDialog && selectedPlan != null) {
        val plan = selectedPlan!!
        val prefilledMsg = buildString {
            append("Hello Mr Luma! I want to buy MAYA AI Premium.\n")
            append("Plan: ${plan.name} (${plan.durationLabel})\n")
            append("Price: ${plan.priceBdt}")
            acct?.username?.takeIf { it.isNotBlank() }?.let { append("\nUsername: $it") }
            acct?.email?.takeIf { it.isNotBlank() }?.let { append("\nEmail: $it") }
        }
        Dialog(onDismissRequest = { showPaymentDialog = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(26.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
                    .testTag("payment_options_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Complete Purchase", color = MayaCyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${plan.name} · ${plan.durationLabel} · ${plan.priceBdt}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

                MCard("Normal Payment (Active)") {
                    Body(cfg.paymentInstructions)
                    if (cfg.supportMessage.isNotBlank()) Body(cfg.supportMessage, MayaCyan)
                    PBtn(
                        "Contact WhatsApp",
                        { openSupportUrl(ctx, cfg.whatsappUrl, prefilledMsg, isWhatsApp = true, "WhatsApp") },
                        Modifier.fillMaxWidth().testTag("contact_whatsapp_btn"),
                        color = Green,
                        filled = true
                    )
                    PBtn(
                        "Contact Telegram",
                        { openSupportUrl(ctx, cfg.telegramUrl, prefilledMsg, isWhatsApp = false, "Telegram") },
                        Modifier.fillMaxWidth().testTag("contact_telegram_btn"),
                        color = MayaCyan,
                        filled = true
                    )
                }

                MCard("Auto Payment") {
                    Text("Auto Payment — Coming Soon", color = Gold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Body("Automated instant gateway checkout is coming soon. After receiving your key from support, log in and activate it with your account.")
                }

                PBtn(
                    "I Have a Licence Key → Activate",
                    {
                        showPaymentDialog = false
                        nav.navigate("activate")
                    },
                    Modifier.fillMaxWidth().testTag("goto_activate_from_buy"),
                    filled = true
                )
                TextButton(
                    onClick = { showPaymentDialog = false },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Close", color = p.sub)
                }
            }
        }
    }
}

@Composable
fun ActivateLicenceScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val acct by vm.userAccount.collectAsState()
    val access by vm.accessState.collectAsState()

    var isSignUpMode by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var licenceKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }
    var authFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Page(nav, "Account & Licence", "Log in or Sign up & activate Premium", Icons.Filled.VpnKey, MayaCyan) {
        MCard("MAYA Account") {
            if (acct == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Log In", { isSignUpMode = false; authFeedback = null }, Modifier.weight(1f).testTag("tab_login"), filled = !isSignUpMode)
                    PBtn("Sign Up", { isSignUpMode = true; authFeedback = null }, Modifier.weight(1f).testTag("tab_signup"), filled = isSignUpMode)
                }

                if (isSignUpMode) {
                    Body("Create an account with username, email & password to save and activate your Premium Licence.")
                    MField(username, { username = it }, "Username", Modifier.fillMaxWidth().testTag("signup_username_input"))
                    MField(email, { email = it }, "Email address", Modifier.fillMaxWidth().testTag("signup_email_input"))
                    MField(password, { password = it }, "Password (min 6 chars)", Modifier.fillMaxWidth().testTag("signup_password_input"), password = !showPassword)
                } else {
                    Body("Log in with your username or email and password to activate or restore your Premium Licence.")
                    MField(identifier, { identifier = it }, "Username or Email", Modifier.fillMaxWidth().testTag("login_identifier_input"))
                    MField(password, { password = it }, "Password", Modifier.fillMaxWidth().testTag("login_password_input"), password = !showPassword)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn(if (showPassword) "Hide Password" else "Show Password", { showPassword = !showPassword })
                    PBtn(
                        text = when {
                            authBusy && isSignUpMode -> "Creating…"
                            authBusy -> "Logging in…"
                            isSignUpMode -> "Sign Up"
                            else -> "Log In"
                        },
                        onClick = {
                            authBusy = true
                            authFeedback = null
                            scope.launch {
                                val res = if (isSignUpMode) {
                                    vm.signUpUser(username, email, password)
                                } else {
                                    vm.loginUser(identifier, password)
                                }
                                res.onSuccess { u ->
                                    password = ""
                                    val msg = "Welcome, ${u.username.ifBlank { u.email }}!"
                                    authFeedback = true to msg
                                    toast(ctx, msg)
                                }.onFailure { e ->
                                    authFeedback = false to (e.message ?: "Authentication failed.")
                                }
                                authBusy = false
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("auth_submit_btn"),
                        enabled = !authBusy,
                        filled = true
                    )
                }
            } else {
                val u = acct!!
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = MayaCyan, modifier = Modifier.size(42.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.username.ifBlank { u.displayName.ifBlank { "MAYA User" } }, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        if (u.email.isNotBlank()) Text(u.email, color = p.sub, fontSize = 13.sp)
                    }
                }
                val statusColor = if (u.subscriptionStatus == "PREMIUM" && u.premiumExpiresAtMs > vm.backend.currentServerNowMs()) Green else p.sub
                Body(
                    if (u.subscriptionStatus == "PREMIUM" && u.premiumExpiresAtMs > 0L) {
                        "Subscription: ${u.subscriptionStatus} (${u.activeLicenceName}) · Valid until ${fmtDate(u.premiumExpiresAtMs)}"
                    } else {
                        "Subscription: ${u.subscriptionStatus}"
                    },
                    statusColor
                )
                PBtn(
                    "Log Out",
                    {
                        vm.signOutUser()
                        authFeedback = true to "Logged out."
                    },
                    Modifier.fillMaxWidth().testTag("user_logout_btn"),
                    color = Red
                )
            }
            authFeedback?.let { (ok, msg) ->
                Text(msg, color = if (ok) Green else Red, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        MCard("Activate Licence Key") {
            Body("Paste the licence key sent by Mr Luma support after your payment:")
            MField(
                value = licenceKey,
                onChange = { licenceKey = it },
                label = "Licence Key (e.g. MAYA-XXXX-XXXX-XXXX)",
                modifier = Modifier.fillMaxWidth().testTag("licence_key_input")
            )
            PBtn(
                text = if (busy) "Activating…" else "Activate Licence",
                onClick = {
                    if (acct == null) {
                        feedback = false to "Please Log In or Sign Up above first."
                        return@PBtn
                    }
                    if (licenceKey.trim().length < 6) {
                        feedback = false to "Enter a valid licence key."
                        return@PBtn
                    }
                    busy = true
                    feedback = null
                    scope.launch {
                        vm.activateLicenceKey(licenceKey)
                            .onSuccess { activated ->
                                licenceKey = ""
                                feedback = true to "Premium activated (${activated.activeLicenceName}) until ${fmtDate(activated.premiumExpiresAtMs)}!"
                            }
                            .onFailure { e ->
                                feedback = false to (e.message ?: "Activation failed.")
                            }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("activate_licence_btn"),
                enabled = !busy,
                filled = true
            )

            feedback?.let { (ok, msg) ->
                Text(msg, color = if (ok) Green else Red, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (access is AccessState.PremiumActive) {
            PBtn("Return to Home", { nav.popBackStack("home", inclusive = false) }, Modifier.fillMaxWidth(), filled = true)
        } else {
            PBtn("View Premium Plans →", { nav.navigate("subscription") }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ForceUpdateScreen(update: AppUpdateInfo, vm: MayaVM) {
    val ctx = LocalContext.current
    val p = LocalPal.current
    val downloading by vm.updateDownloading.collectAsState()
    val progress by vm.updateDownloadProgress.collectAsState()
    val err by vm.updateError.collectAsState()
    val apkFile by vm.downloadedApkFile.collectAsState()

    BackHandler(enabled = true) {}

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(MayaMainBg, MayaSecBg, Color(0xFF0A041A))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
            .testTag("force_update_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .glass(28.dp)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(MayaElectricPurple, MayaCyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Column {
                    Text("Mandatory Update Required", color = MayaCyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("MAYA AI V${update.versionName} (Build ${update.versionCode})", color = Color.White, fontSize = 14.sp)
                }
            }

            if (update.title.isNotBlank()) {
                Text(update.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            if (update.description.isNotBlank()) {
                Body(update.description)
            }
            if (update.releaseNotes.isNotBlank()) {
                MCard("What's New") {
                    Body(update.releaseNotes, p.text)
                }
            }
            if (update.fileSizeBytes > 0L || update.checksumSha256.isNotBlank()) {
                val mb = update.fileSizeBytes / (1024f * 1024f)
                Body(
                    buildString {
                        if (update.fileSizeBytes > 0L) append("APK Size: ${"%.2f".format(Locale.US, mb)} MB")
                        if (update.checksumSha256.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("SHA-256: ${update.checksumSha256.take(12)}…")
                        }
                    }
                )
            }

            if (downloading) {
                LinearProgressIndicator(
                    progress = { progress ?: 0f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                    color = MayaCyan,
                    trackColor = p.bg
                )
                Text("Downloading & verifying APK (${((progress ?: 0f) * 100).toInt()}%)…", color = MayaCyan, fontSize = 13.sp)
            }

            err?.let { e ->
                Text("⚠ $e", color = Red, fontSize = 13.sp)
            }

            if (apkFile != null) {
                PBtn(
                    "Install Verified Update",
                    { launchApkInstall(ctx, apkFile!!) },
                    Modifier.fillMaxWidth().testTag("force_update_install_btn"),
                    color = Green,
                    filled = true
                )
            } else {
                PBtn(
                    if (downloading) "Downloading…" else "Download & Install Update",
                    { vm.downloadAndVerifyUpdate(update) },
                    Modifier.fillMaxWidth().testTag("force_update_download_btn"),
                    enabled = !downloading,
                    filled = true
                )
            }
        }
    }
}

@Composable
fun OptionalUpdateDialog(update: AppUpdateInfo, vm: MayaVM) {
    val ctx = LocalContext.current
    val p = LocalPal.current
    val downloading by vm.updateDownloading.collectAsState()
    val progress by vm.updateDownloadProgress.collectAsState()
    val err by vm.updateError.collectAsState()
    val apkFile by vm.downloadedApkFile.collectAsState()

    Dialog(onDismissRequest = { if (!downloading) vm.dismissOptionalUpdate() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .glass(26.dp)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .testTag("optional_update_dialog"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Update Available · V${update.versionName}", color = MayaCyan, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (update.title.isNotBlank()) Text(update.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (update.description.isNotBlank()) Body(update.description)
            if (update.releaseNotes.isNotBlank()) Body(update.releaseNotes, p.text)

            if (downloading) {
                LinearProgressIndicator(
                    progress = { progress ?: 0f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                    color = MayaCyan,
                    trackColor = p.bg
                )
            }
            err?.let { Text("⚠ $it", color = Red, fontSize = 13.sp) }

            if (apkFile != null) {
                PBtn(
                    "Install Verified APK",
                    { launchApkInstall(ctx, apkFile!!) },
                    Modifier.fillMaxWidth().testTag("optional_update_install_btn"),
                    color = Green,
                    filled = true
                )
            } else {
                PBtn(
                    if (downloading) "Downloading…" else "Update Now",
                    { vm.downloadAndVerifyUpdate(update) },
                    Modifier.fillMaxWidth().testTag("optional_update_now_btn"),
                    enabled = !downloading,
                    filled = true
                )
            }
            if (!downloading) {
                PBtn(
                    "Later",
                    { vm.dismissOptionalUpdate() },
                    Modifier.fillMaxWidth().testTag("optional_update_later_btn")
                )
            }
        }
    }
}
