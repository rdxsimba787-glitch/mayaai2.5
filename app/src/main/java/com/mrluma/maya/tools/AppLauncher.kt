package com.mrluma.maya.tools

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class AppInfo(val label: String, val pkg: String)

object AppLauncher {
    val WELL_KNOWN_PACKAGES: Map<String, List<Pair<String, String>>> = mapOf(
        "youtube" to listOf("com.google.android.youtube" to "YouTube"),
        "youtube music" to listOf("com.google.android.apps.youtube.music" to "YouTube Music"),
        "whatsapp" to listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business"),
        "whatsapp business" to listOf("com.whatsapp.w4b" to "WhatsApp Business"),
        "facebook" to listOf("com.facebook.katana" to "Facebook", "com.facebook.lite" to "Facebook Lite"),
        "messenger" to listOf("com.facebook.orca" to "Messenger", "com.facebook.mlite" to "Messenger Lite"),
        "telegram" to listOf("org.telegram.messenger" to "Telegram", "org.telegram.plus" to "Plus Messenger"),
        "instagram" to listOf("com.instagram.android" to "Instagram"),
        "tiktok" to listOf("com.zhiliaoapp.musically" to "TikTok", "com.ss.android.ugc.trill" to "TikTok"),
        "chrome" to listOf("com.android.chrome" to "Chrome"),
        "gmail" to listOf("com.google.android.gm" to "Gmail"),
        "maps" to listOf("com.google.android.apps.maps" to "Maps"),
        "play store" to listOf("com.android.vending" to "Google Play Store"),
        "spotify" to listOf("com.spotify.music" to "Spotify"),
        "netflix" to listOf("com.netflix.mediaclient" to "Netflix"),
        "calculator" to listOf("com.google.android.calculator" to "Calculator", "com.miui.calculator" to "Calculator", "com.android.calculator2" to "Calculator"),
        "gallery" to listOf("com.google.android.apps.photos" to "Photos", "com.miui.gallery" to "Gallery"),
        "phone" to listOf("com.google.android.dialer" to "Phone", "com.android.dialer" to "Phone", "com.android.contacts" to "Phone"),
        "messages" to listOf("com.google.android.apps.messaging" to "Messages", "com.android.mms" to "Messages"),
        "termux" to listOf("com.termux" to "Termux")
    )

    fun installed(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, PackageManager.MATCH_ALL)
            .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    fun search(ctx: Context, q: String): List<AppInfo> {
        val s = q.lowercase().trim()
        if (s.isBlank()) return emptyList()
        return installed(ctx).filter { it.label.lowercase().contains(s) || it.pkg.lowercase().contains(s) }
            .sortedBy { if (it.label.lowercase() == s) 0 else if (it.label.lowercase().startsWith(s)) 1 else 2 }
    }

    fun findBestMatch(ctx: Context, query: String): AppInfo? {
        val q = query.lowercase().trim()
        if (q.isBlank()) return null
        val pm = ctx.packageManager
        WELL_KNOWN_PACKAGES[q]?.forEach { (pkg, fallbackLabel) ->
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                val appLabel = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(fallbackLabel)
                return AppInfo(appLabel, pkg)
            }
        }
        return search(ctx, q).firstOrNull()
    }

    fun open(ctx: Context, pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true
    }
}
