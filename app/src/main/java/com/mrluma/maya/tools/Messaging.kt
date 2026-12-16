package com.mrluma.maya.tools

import android.content.Context
import android.content.Intent
import android.net.Uri

object Messaging {
    val APPS = linkedMapOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business", "com.facebook.orca" to "Messenger", "org.telegram.messenger" to "Telegram")

    /** Opens the chosen app with the draft filled in. The USER must press Send inside that app. Nothing is sent silently. */
    fun openWithDraft(ctx: Context, pkg: String, phone: String?, text: String): Boolean {
        val digits = phone?.filter { it.isDigit() }.orEmpty()
        if (pkg.startsWith("com.whatsapp") && digits.isNotEmpty()) {
            val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits?text=" + Uri.encode(text)))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(waIntent) }.isSuccess) return true
        }
        val sendIntent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(sendIntent) }.isSuccess) return true

        if (pkg == "org.telegram.messenger") {
            val tgIntent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://msg?text=" + Uri.encode(text)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(tgIntent) }.isSuccess) return true
        }
        return false
    }
    fun openApp(ctx: Context, pkg: String) = AppLauncher.open(ctx, pkg)
}
