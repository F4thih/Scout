package com.pocketcore.assistant.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Opt-in, on-demand AccessibilityService.
 * Does NOT log or monitor in the background; only reads visible non-password
 * text nodes when explicitly requested by AssistantOverlayActivity.
 */
class ScoutAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ScoutAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null

        fun captureVisibleScreenText(maxChars: Int = 2500): String {
            val service = instance ?: return ""
            val root = service.rootInActiveWindow ?: return ""
            val sb = StringBuilder()
            collectText(root, sb, maxChars)
            return sb.toString().trim()
        }

        private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, maxChars: Int) {
            if (node == null || sb.length >= maxChars) return
            if (node.isPassword) return

            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() && text.length > 1) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(text)
            }
            for (i in 0 until node.childCount) {
                if (sb.length >= maxChars) break
                collectText(node.getChild(i), sb, maxChars)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no-op: we never monitor or log background events.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
