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
import androidx.credentials.CredentialManager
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
        toast(ctx, "Downloaded APK file is missing. Please download again.")
        return false
    }
    if (!ctx.packageManager.canRequestPackageInstalls()) {
        toast(ctx, "Allow 'Install unknown apps' for MAYA AI, then tap Install Now.")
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
        toast(ctx, "Could not launch installer: ${e.message}")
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
    val user by vm.currentUser.collectAsState()
    val checking by vm.checkingAccess.collectAsState()

    var selectedPlan by remember { mutableStateOf<PlanOption?>(null) }
    var showPaymentDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.reloadAppConfig()
    }

    Page(nav, "Premium & Trial", "Unlock unlimited MAYA AI voice & chat", Icons.Filled.WorkspacePremium, MayaElectricPurple) {
        // Current Access Status Banner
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
                        is AccessState.PremiumActive -> Body("Expires: ${fmtDate(st.expiresAtMs)} · Linked: ${st.email}", Green)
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
                    if (user == null) "Activate Key" else "Licence & Account",
                    { nav.navigate("activate") },
                    Modifier.weight(1f).testTag("open_activate_screen"),
                    filled = true
                )
            }
        }

        // Premium Plans List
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

        // Auto Payment Preview Card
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
            user?.email?.takeIf { it.isNotBlank() }?.let { append("\nGoogle Email: $it") }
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
                    Body("Automated instant gateway checkout is coming soon. After receiving your key from support, activate it with Google Login.")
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
    val credentialManager = remember(ctx) { CredentialManager.create(ctx) }
    val user by vm.currentUser.collectAsState()
    val acct by vm.userAccount.collectAsState()
    val access by vm.accessState.collectAsState()

    var licenceKey by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var authBusy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    LaunchedEffect(Unit) {
        if (user == null) {
            attemptAutoSignIn(
                context = ctx,
                credentialManager = credentialManager,
                onAuthSuccess = { u -> vm.onGoogleSignedIn(u) },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    Page(nav, "Licence Activation", "Sign in with Google & activate Premium", Icons.Filled.VpnKey, MayaCyan) {
        // Google Account Sign-In Card
        MCard("Google Account") {
            if (user == null) {
                Body("Sign in with Google to bind your Premium Licence to your account and keep your subscription active even if you reinstall MAYA AI.")
                PBtn(
                    if (authBusy) "Signing in…" else "Sign in with Google",
                    {
                        authBusy = true
                        feedback = null
                        onGoogleSignInClicked(
                            context = ctx,
                            credentialManager = credentialManager,
                            onAuthSuccess = { u ->
                                authBusy = false
                                vm.onGoogleSignedIn(u)
                                feedback = true to "Signed in as ${u.email}"
                            },
                            onAuthError = { msg ->
                                authBusy = false
                                feedback = false to msg
                            },
                            scope = scope,
                            onAuthCancelled = { authBusy = false }
                        )
                    },
                    Modifier.fillMaxWidth().testTag("google_signin_btn"),
                    enabled = !authBusy,
                    filled = true
                )
            } else {
                val u = user!!
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = MayaCyan, modifier = Modifier.size(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.displayName?.ifBlank { "Google User" } ?: "Google User", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(u.email ?: "", color = p.sub, fontSize = 13.sp)
                    }
                    if (u.isVerifiedAdmin()) {
                        Text(
                            "ADMIN",
                            color = Color(0xFF060B22),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MayaCyan)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                acct?.let { a ->
                    val statusColor = if (a.subscriptionStatus == "PREMIUM" && a.premiumExpiresAtMs > vm.backend.currentServerNowMs()) Green else p.sub
                    Body(
                        if (a.subscriptionStatus == "PREMIUM" && a.premiumExpiresAtMs > 0L) {
                            "Subscription: ${a.subscriptionStatus} (${a.activeLicenceName}) · Valid until ${fmtDate(a.premiumExpiresAtMs)}"
                        } else {
                            "Subscription: ${a.subscriptionStatus}"
                        },
                        statusColor
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn(
                        "Sign Out",
                        {
                            signOutGoogle(credentialManager, scope) {
                                feedback = true to "Signed out."
                            }
                        },
                        Modifier.weight(1f).testTag("google_signout_btn"),
                        color = Red
                    )
                    if (u.isVerifiedAdmin()) {
                        PBtn(
                            "Open Admin Panel",
                            { nav.navigate("admin") },
                            Modifier.weight(1f).testTag("open_admin_from_account"),
                            filled = true
                        )
                    }
                }
            }
        }

        // Licence Key Entry Card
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
                    if (user == null) {
                        feedback = false to "Please sign in with Google above first."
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

    // Mandatory updates cannot be dismissed via system back button.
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
