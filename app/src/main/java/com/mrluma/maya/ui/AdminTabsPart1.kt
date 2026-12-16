package com.mrluma.maya.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrluma.maya.data.AdminDashboardStats
import com.mrluma.maya.data.LicenceRecord
import com.mrluma.maya.data.PREMIUM_PLANS
import kotlinx.coroutines.launch

@Composable
fun AdminDashboardTab(
    stats: AdminDashboardStats?,
    busy: Boolean,
    onRefresh: () -> Unit
) {
    val p = LocalPal.current
    MCard("Live Cloud Overview") {
        PBtn(
            if (busy) "Refreshing…" else "Refresh Dashboard",
            onRefresh,
            Modifier.fillMaxWidth().testTag("admin_refresh_btn"),
            enabled = !busy,
            filled = true
        )
        if (stats != null) {
            val metrics = listOf(
                "Total Users" to stats.totalUsers.toString(),
                "Active Premium" to stats.activePremiumUsers.toString(),
                "Active Trials" to stats.trialUsers.toString(),
                "Expired Users" to stats.expiredUsers.toString(),
                "Total Licences" to stats.totalLicences.toString(),
                "Active Licences" to stats.activeLicences.toString(),
                "Expired Licences" to stats.expiredLicences.toString(),
                "Disabled / Revoked" to stats.disabledLicences.toString()
            )
            metrics.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (k, v) ->
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(p.card2)
                                .border(1.dp, p.border, RoundedCornerShape(18.dp))
                                .padding(12.dp)
                        ) {
                            androidx.compose.material3.Text(v, color = MayaCyan, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                            androidx.compose.material3.Text(k, color = p.sub, fontSize = 12.sp)
                        }
                    }
                }
            }
            Body("Current App Version: ${stats.currentAppVersion}", MayaCyan)
        } else {
            Body("Tap Refresh Dashboard to load live Firestore metrics.")
        }
    }
}

@Composable
fun AdminLicencesTab(
    vm: MayaVM,
    licences: List<LicenceRecord>,
    licenceKeys: Map<String, String>,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    onBanner: (Boolean, String) -> Unit,
    onReload: () -> Unit
) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var licName by remember { mutableStateOf("Monthly Premium") }
    var durationDays by remember { mutableStateOf("30") }
    var maxUsers by remember { mutableStateOf("1") }
    var customKey by remember { mutableStateOf("") }
    var generatedKey by remember { mutableStateOf<String?>(null) }
    var searchQ by remember { mutableStateOf("") }

    MCard("Generate New Licence") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PREMIUM_PLANS.forEach { plan ->
                PBtn("${plan.durationLabel} (${plan.priceBdt})", {
                    licName = "${plan.name} Premium"
                    durationDays = plan.durationDays.toString()
                })
            }
        }
        MField(licName, { licName = it }, "Licence Name", Modifier.fillMaxWidth().testTag("admin_lic_name"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MField(durationDays, { durationDays = it.filter(Char::isDigit) }, "Days", Modifier.weight(1f), keyboard = KeyboardType.Number)
            MField(maxUsers, { maxUsers = it.filter(Char::isDigit) }, "Max Users", Modifier.weight(1f), keyboard = KeyboardType.Number)
        }
        MField(customKey, { customKey = it }, "Custom Key (optional, min 6 chars)")
        PBtn(
            "Generate Licence Key",
            {
                val d = durationDays.toLongOrNull() ?: 30L
                val m = maxUsers.toLongOrNull() ?: 1L
                scope.launch {
                    onBusy(true)
                    vm.backend.generateLicence(licName, d, m, customKey)
                        .onSuccess { (rawKey, _) ->
                            generatedKey = rawKey
                            customKey = ""
                            onBanner(true, "Licence created and saved to Firestore.")
                            onReload()
                        }
                        .onFailure { onBanner(false, it.message ?: "Failed to create licence.") }
                    onBusy(false)
                }
            },
            Modifier.fillMaxWidth().testTag("admin_generate_lic_btn"),
            enabled = !busy,
            filled = true
        )

        generatedKey?.let { key ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Green.copy(0.14f))
                    .border(1.dp, Green, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                androidx.compose.material3.Text("New Licence Key Created", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                androidx.compose.material3.Text(key, color = Color.White, fontSize = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                PBtn("Copy Licence Key", { copyText(ctx, key) }, Modifier.fillMaxWidth(), filled = true)
            }
        }
    }

    MCard("All Licences (${licences.size})") {
        MField(searchQ, { searchQ = it }, "Search by name, key, or status")
        val filtered = licences.filter { lic ->
            val fullKey = licenceKeys[lic.id].orEmpty()
            searchQ.isBlank() ||
                lic.licenceName.contains(searchQ, true) ||
                lic.keyMasked.contains(searchQ, true) ||
                fullKey.contains(searchQ, true) ||
                lic.status.contains(searchQ, true)
        }
        if (filtered.isEmpty()) Body("No licences match your filter.")
        filtered.forEach { lic ->
            val fullKey = licenceKeys[lic.id].orEmpty()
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
                    Column(Modifier.weight(1f)) {
                        androidx.compose.material3.Text(lic.licenceName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        androidx.compose.material3.Text(
                            fullKey.ifBlank { lic.keyMasked },
                            color = MayaCyan,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    androidx.compose.material3.Text(
                        lic.status,
                        color = when (lic.status) {
                            "ACTIVE" -> Green
                            "REVOKED" -> Red
                            else -> Gold
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Body("Users: ${lic.currentUsers} / ${lic.maxUsers} · Duration: ${lic.durationDays}d")
                if (lic.firstActivatedAt != null) {
                    Body("Activated: ${fmtDateTime(lic.firstActivatedAt.toDate().time)} · Expires: ${if (lic.expiresAtMs > 0L) fmtDate(lic.expiresAtMs) else "On first use"}")
                } else {
                    Body("Not activated yet (starts countdown on activation)")
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (fullKey.isNotBlank()) PBtn("Copy", { copyText(ctx, fullKey) })
                    PBtn("+30d", {
                        scope.launch {
                            vm.backend.extendLicenceDuration(lic.id, 30L)
                                .onSuccess { onBanner(true, "Extended ${lic.licenceName} by 30 days."); onReload() }
                                .onFailure { onBanner(false, it.message ?: "Failed") }
                        }
                    })
                    val nextStatus = if (lic.status == "ACTIVE") "DISABLED" else "ACTIVE"
                    PBtn(if (lic.status == "ACTIVE") "Disable" else "Enable", {
                        scope.launch {
                            vm.backend.updateLicenceStatus(lic.id, nextStatus)
                                .onSuccess { onBanner(true, "Licence marked $nextStatus."); onReload() }
                                .onFailure { onBanner(false, it.message ?: "Failed") }
                        }
                    }, color = Gold)
                    if (lic.status != "REVOKED") {
                        PBtn("Revoke", {
                            scope.launch {
                                vm.backend.updateLicenceStatus(lic.id, "REVOKED")
                                    .onSuccess { onBanner(true, "Licence revoked."); onReload() }
                                    .onFailure { onBanner(false, it.message ?: "Failed") }
                            }
                        }, color = Red)
                    }
                }
            }
        }
    }
}
