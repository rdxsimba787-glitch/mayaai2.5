package com.mrluma.maya.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mrluma.maya.data.g

@Composable
fun MayaRoot(vm: MayaVM = viewModel()) {
    val prefs by vm.prefs.collectAsState()
    val publishedUpdate by vm.publishedUpdate.collectAsState()
    val updateDismissed by vm.updateDismissed.collectAsState()
    val pal = Pals.firstOrNull { it.name == prefs.g("theme", Pals[0].name) } ?: Pals[0]
    CompositionLocalProvider(LocalPal provides pal) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = pal.accent,
                background = pal.bg,
                surface = pal.card,
                onSurface = pal.text,
                onBackground = pal.text,
                secondary = pal.accent2
            )
        ) {
            val nav = rememberNavController()
            LaunchedEffect(Unit) {
                vm.navRequests.collect { route ->
                    runCatching { nav.navigate(route) }
                }
            }
            NavHost(
                nav,
                "home",
                enterTransition = { fadeIn(tween(160)) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(160)) }
            ) {
                composable("home") { HomeScreen(nav, vm) }
                composable("menu") { MenuScreen(nav, vm) }
                composable("subscription") { SubscriptionScreen(nav, vm) }
                composable("activate") { ActivateLicenceScreen(nav, vm) }
                composable("admin") { AdminPanelScreen(nav, vm) }
                composable("chats") { ChatListScreen(nav, vm) }
                composable("chat/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                    ChatScreen(nav, vm, it.arguments?.getLong("id") ?: 0L)
                }
                composable("memory") { MemoryScreen(nav, vm) }
                composable("conversation") { ConversationScreen(nav, vm) }
                composable("camera") { CameraScreen(nav, vm) }
                composable("reminders") { RemindersScreen(nav, vm) }
                composable("expenses") { ExpensesScreen(nav, vm) }
                composable("people") { PeopleScreen(nav, vm) }
                composable("messages") { MessagesScreen(nav, vm) }
                composable("profile") { ProfileScreen(nav, vm) }
                composable("aimodel") { AiModelScreen(nav, vm) }
                composable("apikey") { ApiKeyScreen(nav, vm) }
                composable("voiceengine") { VoiceEngineScreen(nav, vm) }
                composable("voicepack") { VoicePackScreen(nav, vm) }
                composable("globalvoice") { GlobalVoiceScreen(nav, vm) }
                composable("language") { LanguageScreen(nav, vm) }
                composable("themes") { ThemesScreen(nav, vm) }
                composable("prefs") { PrefsScreen(nav, vm) }
                composable("smart") { SmartScreen(nav, vm) }
                composable("about") { AboutScreen(nav, vm) }
                composable("permissions") { PermissionsScreen(nav, vm) }
                composable("automation") { AutomationScreen(nav, vm) }
                composable("scan") { ScanScreen(nav, vm) }
                composable("glow") { GlowScreen(nav, vm) }
                composable("floating") { FloatingScreen(nav, vm) }
                composable("termux") { TermuxScreen(nav, vm) }
                composable("code") { CodeScreen(nav, vm) }
                composable("website") { WebsiteScreen(nav, vm) }
                composable("apk") { ApkScreen(nav, vm) }
                composable("history") { HistoryScreen(nav, vm) }
            }

            publishedUpdate?.let { upd ->
                if (upd.mandatory) {
                    ForceUpdateScreen(update = upd, vm = vm)
                } else if (!updateDismissed) {
                    OptionalUpdateDialog(update = upd, vm = vm)
                }
            }
        }
    }
}
