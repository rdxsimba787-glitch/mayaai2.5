package com.mrluma.maya.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class ScreenContextSnapshot(
    val packageName: String,
    val visibleText: String,
    val clickableLabels: List<String>,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Clean helper for checking AccessibilityService activation, opening Android Accessibility settings,
 * and safely reading screen context or performing UI actions when user-enabled.
 */
object AccessibilityHelper {

    fun isServiceEnabled(context: Context): Boolean {
        if (MayaAccessibilityService.isConnected.value || MayaAccessibilityService.instance != null) {
            return true
        }
        val expected = ComponentName(context, MayaAccessibilityService::class.java)
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val activeMatch = runCatching {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val si = info.resolveInfo?.serviceInfo
                    si != null && si.packageName == expected.packageName && si.name == expected.className
                } == true
        }.getOrDefault(false)
        if (activeMatch) return true

        val enabledSetting = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        val full = expected.flattenToString()
        val short = expected.flattenToShortString()
        return enabledSetting.split(':').any { it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true) }
    }

    fun openAccessibilitySettings(context: Context) {
        val componentName = ComponentName(context, MayaAccessibilityService::class.java).flattenToString()
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(":settings:fragment_args_key", componentName)
            putExtra(
                ":settings:show_fragment_args",
                Bundle().apply { putString(":settings:fragment_args_key", componentName) }
            )
        }
        runCatching { context.startActivity(intent) }
    }

    fun readScreenContext(): ScreenContextSnapshot? =
        MayaAccessibilityService.instance?.captureScreenSnapshot() ?: MayaAccessibilityService.currentScreenContext.value

    fun clickButton(label: String): Boolean =
        MayaAccessibilityService.instance?.clickByText(label) == true

    fun scroll(forward: Boolean): Boolean =
        MayaAccessibilityService.instance?.scroll(forward) == true

    fun goHome(): Boolean =
        MayaAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) == true

    fun goBack(): Boolean =
        MayaAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true

    fun inputTextOnFocused(text: String): Boolean =
        MayaAccessibilityService.instance?.setTextOnFocusedNode(text) == true
}
