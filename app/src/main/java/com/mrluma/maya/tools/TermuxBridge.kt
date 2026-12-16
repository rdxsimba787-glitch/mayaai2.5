package com.mrluma.maya.tools

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * User-approved Termux integration. Uses Termux's official RUN_COMMAND intent. It only works when the user:
 *  1. installed Termux from F-Droid/GitHub, 2. added `allow-external-apps=true` to ~/.termux/termux.properties,
 *  3. granted MAYA the "Run commands in Termux" permission. MAYA never runs anything without a confirmation dialog.
 */
@SuppressLint("SdCardPath")
object TermuxBridge {
    // External package paths required by Termux RUN_COMMAND API (cannot use Context.filesDir).
    const val HOME = "/data/data/com.termux/files/home"
    const val BASH = "/data/data/com.termux/files/usr/bin/bash"

    fun installed(ctx: Context) = try { ctx.packageManager.getPackageInfo("com.termux", 0); true } catch (e: PackageManager.NameNotFoundException) { false }

    /** Returns null on success or an error message. */
    fun run(ctx: Context, command: String, workdir: String = HOME): String? {
        if (!installed(ctx)) return "Termux is not installed."
        val i = Intent("com.termux.RUN_COMMAND").setClassName("com.termux", "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", command))
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", workdir)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
        return try { ctx.startService(i); null } catch (e: SecurityException) {
            "Termux refused. Grant MAYA the 'Run commands in Termux' permission in Android app settings and set allow-external-apps=true in ~/.termux/termux.properties."
        } catch (e: Exception) { "Could not start Termux: ${e.message}" }
    }

    fun unzipCommand(zipName: String) = "mkdir -p ~/projects && unzip -o ~/storage/downloads/MAYA/$zipName -d ~/projects && ls ~/projects"
}
