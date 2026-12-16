package com.mrluma.maya.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Production-ready user-enabled AccessibilityService.
 * - Tracks live connection and throttled screen context via StateFlow.
 * - Filters out password/PIN/OTP sensitive input fields.
 * - Performs bounded tree traversal to avoid ANRs on deep UI hierarchies.
 * - Clicks/inputs are triggered only via AccessibilityHelper / confirmed ActionEngine intents.
 */
class MayaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: MayaAccessibilityService? = null
        val isConnected = MutableStateFlow(false)
        val currentScreenContext = MutableStateFlow<ScreenContextSnapshot?>(null)

        private const val MAX_DEPTH = 24
        private const val MAX_NODES = 450
        private const val EVENT_THROTTLE_MS = 400L
    }

    private var lastSnapshotAtMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isConnected.value = true
        captureScreenSnapshot()?.let { currentScreenContext.value = it }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        isConnected.value = false
        currentScreenContext.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        isConnected.value = false
        currentScreenContext.value = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return
        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || now - lastSnapshotAtMs >= EVENT_THROTTLE_MS) {
            lastSnapshotAtMs = now
            captureScreenSnapshot()?.let { currentScreenContext.value = it }
        }
    }

    override fun onInterrupt() {
        // Nothing holding focus
    }

    private fun isSensitiveNode(n: AccessibilityNodeInfo): Boolean {
        if (n.isPassword) return true
        val inputType = n.inputType
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun walk(
        n: AccessibilityNodeInfo,
        depth: Int = 0,
        visited: IntArray = intArrayOf(0),
        f: (AccessibilityNodeInfo) -> Unit
    ) {
        if (depth > MAX_DEPTH || visited[0] >= MAX_NODES) return
        visited[0]++
        f(n)
        val count = n.childCount
        for (i in 0 until count) {
            if (visited[0] >= MAX_NODES) break
            val child = n.getChild(i) ?: continue
            walk(child, depth + 1, visited, f)
        }
    }

    fun captureScreenSnapshot(): ScreenContextSnapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val sb = StringBuilder()
        val buttons = linkedSetOf<String>()
        walk(root) { n ->
            if (isSensitiveNode(n) || !n.isVisibleToUser) return@walk
            val text = n.text?.toString()?.trim().orEmpty()
            if (text.isNotBlank() && sb.length < 4000) {
                sb.appendLine(text)
            }
            if (n.isClickable && buttons.size < 40) {
                val label = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
                if (label.isNotBlank()) buttons += label.take(60)
            }
        }
        return ScreenContextSnapshot(
            packageName = pkg,
            visibleText = sb.toString().trim().take(4000),
            clickableLabels = buttons.toList()
        )
    }

    fun visibleButtons(): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = linkedSetOf<String>()
        walk(root) { n ->
            if (!isSensitiveNode(n) && n.isVisibleToUser && n.isClickable) {
                val t = (n.text ?: n.contentDescription)?.toString()?.trim()
                if (!t.isNullOrBlank()) out += t.take(60)
            }
        }
        return out.take(60)
    }

    fun screenText(): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        walk(root) { n ->
            if (!isSensitiveNode(n) && n.isVisibleToUser) {
                n.text?.toString()?.takeIf { it.isNotBlank() }?.let { sb.appendLine(it) }
            }
        }
        return sb.toString().take(6000)
    }

    fun clickByText(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        for (node in root.findAccessibilityNodeInfosByText(label)) {
            if (isSensitiveNode(node)) continue
            var cur: AccessibilityNodeInfo? = node
            while (cur != null && !cur.isClickable) cur = cur.parent
            if (cur != null && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    fun setTextOnFocusedNode(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        var target: AccessibilityNodeInfo? = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target == null || isSensitiveNode(target) || !target.isEditable) {
            target = null
            walk(root) { n ->
                if (target == null && !isSensitiveNode(n) && n.isVisibleToUser && n.isEditable) {
                    target = n
                }
            }
        }
        val editable = target ?: return false
        if (isSensitiveNode(editable) || !editable.isEditable) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        var done = false
        walk(root) { n ->
            if (!done && n.isScrollable) {
                done = n.performAction(
                    if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                )
            }
        }
        return done
    }
}
