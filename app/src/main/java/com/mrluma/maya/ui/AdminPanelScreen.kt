package com.mrluma.maya.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mrluma.maya.data.*
import kotlinx.coroutines.launch

@Composable
fun AdminPanelScreen(nav: NavController, vm: MayaVM) {
    val scope = rememberCoroutineScope()
    val user by vm.currentUser.collectAsState()
    val cfg by vm.appConfig.collectAsState()

    var tab by remember { mutableStateOf("Dashboard") }
    var busy by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<AdminDashboardStats?>(null) }
    var licences by remember { mutableStateOf<List<LicenceRecord>>(emptyList()) }
    var trials by remember { mutableStateOf<List<DeviceTrial>>(emptyList()) }
    var banner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val licenceKeys = remember { mutableMapOf<String, String>() }

    fun reloadAll() {
        scope.launch {
            busy = true
            vm.reloadAppConfig()
            vm.backend.fetchDashboardStats()
                .onSuccess { stats = it }
                .onFailure { banner = false to (it.message ?: "Failed to load stats") }
            vm.backend.fetchAllLicences()
                .onSuccess { licences = it }
            vm.backend.fetchAllTrials()
                .onSuccess { trials = it }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        if (user.isVerifiedAdmin()) reloadAll()
    }

    Page(nav, "Admin Panel", "Licences, trials, updates & cloud config", Icons.Filled.AdminPanelSettings, Color(0xFFFF5CE0)) {
        if (!user.isVerifiedAdmin()) {
            MCard("Restricted Access") {
                Body("Sign in with the verified Admin Google account to manage MAYA AI cloud settings and licences.")
                PBtn("Open Google & Licence Screen", { nav.navigate("activate") }, Modifier.fillMaxWidth(), filled = true)
            }
            return@Page
        }

        banner?.let { (ok, msg) ->
            Text(
                msg,
                color = if (ok) Green else Red,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background((if (ok) Green else Red).copy(alpha = 0.14f))
                    .border(1.dp, if (ok) Green else Red, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            )
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Dashboard", "Licences", "Trials", "Settings", "Updates").forEach { name ->
                PBtn(name, { tab = name }, filled = tab == name)
            }
        }

        when (tab) {
            "Dashboard" -> AdminDashboardTab(stats = stats, busy = busy, onRefresh = { reloadAll() })
            "Licences" -> AdminLicencesTab(
                vm = vm,
                licences = licences,
                licenceKeys = licenceKeys,
                busy = busy,
                onBusy = { busy = it },
                onBanner = { ok, msg -> banner = ok to msg },
                onReload = { reloadAll() }
            )
            "Trials" -> AdminTrialsTab(
                vm = vm,
                cfg = cfg,
                trials = trials,
                onBanner = { ok, msg -> banner = ok to msg },
                onReload = { reloadAll() }
            )
            "Settings" -> AdminSettingsTab(
                vm = vm,
                cfg = cfg,
                onBanner = { ok, msg -> banner = ok to msg }
            )
            "Updates" -> AdminUpdatesTab(
                vm = vm,
                busy = busy,
                onBusy = { busy = it },
                onBanner = { ok, msg -> banner = ok to msg }
            )
        }
    }
}
