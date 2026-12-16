package com.mrluma.maya.tools

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class AppInfo(val label: String, val pkg: String)

object AppLauncher {
    fun installed(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, PackageManager.MATCH_ALL)
            .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }
    fun search(ctx: Context, q: String): List<AppInfo> {
        val s = q.lowercase().trim()
        return installed(ctx).filter { it.label.lowercase().contains(s) || it.pkg.lowercase().contains(s) }
            .sortedBy { if (it.label.lowercase() == s) 0 else if (it.label.lowercase().startsWith(s)) 1 else 2 }
    }
    fun open(ctx: Context, pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); return true
    }
}
