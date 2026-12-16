package com.mrluma.maya.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrluma.maya.data.*
import kotlinx.coroutines.launch

@Composable
fun AdminTrialsTab(
    vm: MayaVM,
    cfg: AppConfig,
    trials: List<DeviceTrial>,
    onBanner: (Boolean, String) -> Unit,
    onReload: () -> Unit
) {
    val p = LocalPal.current
    val scope = rememberCoroutineScope()
    var defaultMins by remember(cfg.defaultTrialMinutes) { mutableStateOf(cfg.defaultTrialMinutes.toString()) }
    var trialEnabled by remember(cfg.trialEnabled) { mutableStateOf(cfg.trialEnabled) }
    var filterStatus by remember { mutableStateOf("ALL") }
    var searchTrial by remember { mutableStateOf("") }

    MCard("Global Trial Policy") {
        MField(defaultMins, { defaultMins = it.filter(Char::isDigit) }, "Default Trial Duration (minutes)", keyboard = KeyboardType.Number)
        SwitchRow("Enable Free Trial for New Devices", trialEnabled, { trialEnabled = it })
        PBtn("Save Trial Policy", {
            val mins = (defaultMins.toLongOrNull() ?: DEFAULT_TRIAL_MINUTES).coerceIn(1L, 1440L)
            scope.launch {
                vm.backend.saveAppConfig(cfg.copy(defaultTrialMinutes = mins, trialEnabled = trialEnabled))
                    .onSuccess {
                        vm.reloadAppConfig()
                        onBanner(true, "Trial policy updated ($mins min, enabled=$trialEnabled).")
                    }
                    .onFailure { onBanner(false, it.message ?: "Save failed") }
            }
        }, Modifier.fillMaxWidth().testTag("admin_save_trial_policy_btn"), filled = true)
    }

    MCard("Device Trials (${trials.size})") {
        MField(searchTrial, { searchTrial = it }, "Search install ID or user UID")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ALL", "ACTIVE", "EXPIRED", "REVOKED").forEach { st ->
                PBtn(st, { filterStatus = st }, filled = filterStatus == st)
            }
        }
        val nowMs = vm.backend.currentServerNowMs()
        val shown = trials.filter { tr ->
            (filterStatus == "ALL" || tr.status == filterStatus) &&
                (searchTrial.isBlank() || tr.installId.contains(searchTrial, true) || tr.accountUid.contains(searchTrial, true))
        }
        if (shown.isEmpty()) Body("No device trials match filter.")
        shown.forEach { tr ->
            val remMs = computeTrialRemainingMs(
                tr.trialStart?.toDate()?.time ?: 0L,
                tr.durationMinutes,
                tr.extraMinutes,
                nowMs
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.card2)
                    .border(1.dp, p.border, RoundedCornerShape(18.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Device ${tr.installId.take(12)}…", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(tr.status, color = if (tr.status == "ACTIVE" && remMs > 0L) Green else Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Body("Remaining: ${formatCountdown(remMs / 1000L)} (Base ${tr.durationMinutes}m + Extra ${tr.extraMinutes}m)")
                if (tr.accountUid.isNotBlank()) Body("Linked UID: ${tr.accountUid.take(16)}…")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PBtn("+10m", {
                        scope.launch {
                            vm.backend.extendDeviceTrial(tr.installId, 10L)
                                .onSuccess { onBanner(true, "Extended trial +10m."); onReload() }
                                .onFailure { onBanner(false, it.message ?: "Failed") }
                        }
                    })
                    PBtn("+20m", {
                        scope.launch {
                            vm.backend.extendDeviceTrial(tr.installId, 20L)
                                .onSuccess { onBanner(true, "Extended trial +20m."); onReload() }
                                .onFailure { onBanner(false, it.message ?: "Failed") }
                        }
                    })
                    PBtn("Reset", {
                        scope.launch {
                            vm.backend.resetDeviceTrial(tr.installId, cfg.defaultTrialMinutes)
                                .onSuccess { onBanner(true, "Trial reset to ${cfg.defaultTrialMinutes}m."); onReload() }
                                .onFailure { onBanner(false, it.message ?: "Failed") }
                        }
                    }, color = MayaCyan)
                    if (tr.status != "REVOKED") {
                        PBtn("Revoke", {
                            scope.launch {
                                vm.backend.revokeDeviceTrial(tr.installId)
                                    .onSuccess { onBanner(true, "Trial revoked."); onReload() }
                                    .onFailure { onBanner(false, it.message ?: "Failed") }
                            }
                        }, color = Red)
                    }
                }
            }
        }
    }
}

@Composable
fun AdminSettingsTab(
    vm: MayaVM,
    cfg: AppConfig,
    onBanner: (Boolean, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var whatsappUrl by remember(cfg.whatsappUrl) { mutableStateOf(cfg.whatsappUrl) }
    var telegramUrl by remember(cfg.telegramUrl) { mutableStateOf(cfg.telegramUrl) }
    var paymentInstructions by remember(cfg.paymentInstructions) { mutableStateOf(cfg.paymentInstructions) }
    var supportMsg by remember(cfg.supportMessage) { mutableStateOf(cfg.supportMessage) }
    var publicDate by remember(cfg.publicReleaseDate) { mutableStateOf(cfg.publicReleaseDate) }
    var publicWhatsNew by remember(cfg.publicWhatsNew) { mutableStateOf(cfg.publicWhatsNew) }
    var elevenApiKey by remember(cfg.elevenLabsApiKey) { mutableStateOf(cfg.elevenLabsApiKey) }
    var elevenVoiceId by remember(cfg.elevenLabsVoiceId) { mutableStateOf(cfg.elevenLabsVoiceId) }
    var elevenVoiceName by remember(cfg.elevenLabsVoiceName) { mutableStateOf(cfg.elevenLabsVoiceName) }
    var showElevenKey by remember { mutableStateOf(false) }

    fun saveAllSettings(successMsg: String) {
        val cleanKey = elevenApiKey.trim()
        val cleanVid = elevenVoiceId.trim().ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID }
        val cleanVName = elevenVoiceName.trim().ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_NAME }
        elevenVoiceId = cleanVid
        elevenVoiceName = cleanVName
        scope.launch {
            vm.backend.saveAppConfig(
                cfg.copy(
                    whatsappUrl = whatsappUrl,
                    telegramUrl = telegramUrl,
                    paymentInstructions = paymentInstructions,
                    supportMessage = supportMsg,
                    publicReleaseDate = publicDate,
                    publicWhatsNew = publicWhatsNew,
                    elevenLabsApiKey = cleanKey,
                    elevenLabsVoiceId = cleanVid,
                    elevenLabsVoiceName = cleanVName
                )
            ).onSuccess {
                vm.reloadAppConfig()
                onBanner(true, successMsg)
            }.onFailure { onBanner(false, it.message ?: "Save failed") }
        }
    }

    MCard("ElevenLabs Voice (Admin Cloud Config)") {
        Body("Set the ElevenLabs API key and female voice once here so all MAYA AI users speak with this voice automatically.")
        val maskedStatus = if (elevenApiKey.isNotBlank()) {
            "Cloud API Key: Saved (${"•".repeat(6)}${elevenApiKey.trim().takeLast(4)})"
        } else {
            "Cloud API Key: Not set yet"
        }
        Text(
            maskedStatus,
            color = if (elevenApiKey.isNotBlank()) Green else Gold,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        MField(
            value = elevenApiKey,
            onChange = { elevenApiKey = it },
            label = "ElevenLabs API Key (sk_...)",
            modifier = Modifier.fillMaxWidth().testTag("admin_elevenlabs_api_key"),
            password = !showElevenKey
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn(if (showElevenKey) "Hide Key" else "Show Key", { showElevenKey = !showElevenKey })
            if (elevenApiKey.isNotBlank()) {
                PBtn("Clear Key", { elevenApiKey = "" }, color = Red)
            }
            PBtn("Shirin Default", {
                elevenVoiceId = com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID
                elevenVoiceName = com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_NAME
            }, color = MayaCyan)
        }
        MField(
            value = elevenVoiceId,
            onChange = { elevenVoiceId = it },
            label = "ElevenLabs Voice ID",
            modifier = Modifier.fillMaxWidth().testTag("admin_elevenlabs_voice_id")
        )
        MField(
            value = elevenVoiceName,
            onChange = { elevenVoiceName = it },
            label = "Voice Name",
            modifier = Modifier.fillMaxWidth().testTag("admin_elevenlabs_voice_name")
        )
        PBtn(
            "Save ElevenLabs Config to Cloud",
            { saveAllSettings("ElevenLabs cloud voice settings saved & synced.") },
            Modifier.fillMaxWidth().testTag("admin_save_elevenlabs_btn"),
            filled = true
        )
    }

    MCard("Payment Links & Support") {
        MField(whatsappUrl, { whatsappUrl = it }, "WhatsApp Support URL (e.g. https://wa.me/8801...)", Modifier.fillMaxWidth().testTag("admin_whatsapp_url"))
        MField(telegramUrl, { telegramUrl = it }, "Telegram Support URL (e.g. https://t.me/...)", Modifier.fillMaxWidth().testTag("admin_telegram_url"))
        MField(paymentInstructions, { paymentInstructions = it }, "Payment Instructions", singleLine = false, minLines = 2)
        MField(supportMsg, { supportMsg = it }, "Support Message", singleLine = false)
    }

    MCard("Public About Version Content") {
        Body("Only safe public release notes appear in the public About Version screen. Internal Admin details are never shown there.")
        MField(publicDate, { publicDate = it }, "Public Release Date (YYYY-MM-DD)")
        MField(publicWhatsNew, { publicWhatsNew = it }, "Public What's New (optional override)", singleLine = false, minLines = 3)
        PBtn(
            "Save Settings to Cloud",
            { saveAllSettings("Cloud settings updated successfully.") },
            Modifier.fillMaxWidth().testTag("admin_save_config_btn"),
            filled = true
        )
    }
}

@Composable
fun AdminUpdatesTab(
    vm: MayaVM,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    onBanner: (Boolean, String) -> Unit
) {
    val p = LocalPal.current
    val scope = rememberCoroutineScope()
    var vName by remember { mutableStateOf("2.6.0") }
    var vCode by remember { mutableStateOf("3") }
    var title by remember { mutableStateOf("MAYA AI Update") }
    var shortDesc by remember { mutableStateOf("New features, reliability fixes, and performance upgrades.") }
    var releaseNotes by remember { mutableStateOf("• Improved AI voice streaming\n• Bug fixes and UI polish") }
    var apkUrl by remember { mutableStateOf("") }
    var mandatory by remember { mutableStateOf(false) }

    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var inspected by remember { mutableStateOf<LocalApkInspection?>(null) }
    var uploadingApk by remember { mutableStateOf(false) }

    val pickApk = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            pickedUri = uri
            scope.launch {
                onBusy(true)
                vm.backend.inspectLocalApk(uri)
                    .onSuccess { info ->
                        inspected = info
                        vCode = info.versionCode.toString()
                        if (info.versionName.isNotBlank()) vName = info.versionName
                        onBanner(true, "APK inspected: ${info.packageName} v${info.versionName} (${info.versionCode})")
                    }
                    .onFailure { onBanner(false, it.message ?: "Invalid APK") }
                onBusy(false)
            }
        }
    }

    MCard("1. Pick & Verify APK Package") {
        Body("Select a signed APK matching com.mrluma.maya so checksum and signing certificate can be verified automatically.")
        PBtn("Pick APK File", { pickApk.launch("*/*") }, Modifier.fillMaxWidth().testTag("admin_pick_apk_btn"), filled = true)
        inspected?.let { info ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.card2)
                    .border(1.dp, if (info.compatibleWithApp) Green else Gold, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(info.fileName, color = Color.White, fontWeight = FontWeight.Bold)
                Body("Package: ${info.packageName} · Version: ${info.versionName} (${info.versionCode})")
                Body("Size: ${"%.2f".format(java.util.Locale.US, info.fileSizeBytes / (1024f * 1024f))} MB")
                Body("SHA-256: ${info.checksumSha256.take(20)}…")
                Body(
                    if (info.compatibleWithApp) "✓ ${info.compatibilityNote}" else "⚠ ${info.compatibilityNote}",
                    if (info.compatibleWithApp) Green else Gold
                )
            }
        }
        if (pickedUri != null && inspected != null) {
            PBtn(
                if (uploadingApk) "Uploading to Firebase Storage…" else "Upload Picked APK to Firebase Storage",
                {
                    val u = pickedUri ?: return@PBtn
                    val ins = inspected ?: return@PBtn
                    uploadingApk = true
                    scope.launch {
                        vm.backend.uploadApkToFirebaseStorage(u, ins.versionCode, ins.checksumSha256)
                            .onSuccess { url ->
                                apkUrl = url
                                onBanner(true, "APK uploaded to Firebase Storage!")
                            }
                            .onFailure { onBanner(false, it.message ?: "Upload failed") }
                        uploadingApk = false
                    }
                },
                Modifier.fillMaxWidth().testTag("admin_upload_storage_btn"),
                enabled = !uploadingApk
            )
        }
    }

    MCard("2. Release Details & Force Update") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MField(vName, { vName = it }, "Version Name", Modifier.weight(1f))
            MField(vCode, { vCode = it.filter(Char::isDigit) }, "Version Code", Modifier.weight(1f), keyboard = KeyboardType.Number)
        }
        MField(title, { title = it }, "Update Title")
        MField(shortDesc, { shortDesc = it }, "Short Description", singleLine = false)
        MField(releaseNotes, { releaseNotes = it }, "What's New / Release Notes", singleLine = false, minLines = 3)
        MField(apkUrl, { apkUrl = it }, "HTTPS APK Download URL", Modifier.fillMaxWidth().testTag("admin_apk_url_input"))
        SwitchRow("Mandatory Force Update", mandatory, { mandatory = it }, "Blocks old app versions until users download & install this update.")

        PBtn(
            "Publish Update to Users",
            {
                val code = vCode.toLongOrNull() ?: 0L
                val upd = AppUpdateInfo(
                    versionCode = code,
                    versionName = vName,
                    title = title,
                    description = shortDesc,
                    releaseNotes = releaseNotes,
                    apkUrl = apkUrl,
                    checksumSha256 = inspected?.checksumSha256.orEmpty(),
                    fileSizeBytes = inspected?.fileSizeBytes ?: 0L,
                    signingCertSha256 = inspected?.signingCertSha256.orEmpty(),
                    mandatory = mandatory
                )
                scope.launch {
                    onBusy(true)
                    vm.backend.publishAppUpdate(upd)
                        .onSuccess {
                            vm.refreshBootstrapState(startTrial = false)
                            onBanner(true, "Update V${upd.versionName} (${upd.versionCode}) published!")
                        }
                        .onFailure { onBanner(false, it.message ?: "Publish failed") }
                    onBusy(false)
                }
            },
            Modifier.fillMaxWidth().testTag("admin_publish_update_btn"),
            enabled = !busy && apkUrl.startsWith("https://"),
            filled = true
        )
    }
}
