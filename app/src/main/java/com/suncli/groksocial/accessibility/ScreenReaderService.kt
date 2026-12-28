package com.suncli.groksocial.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Runs only after the user explicitly enables this service in Android Settings.
 * Deliberately keeps a short local snapshot; it does not transmit data.
 */
class ScreenReaderService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val collected = mutableListOf<String>()
        collectText(rootInActiveWindow, collected, 0)
        val safeText = collected
            .map { it.trim() }
            .filter { it.length in 2..300 && !looksSensitive(it) }
            .distinct()
            .take(40)
            .joinToString("\n")

        if (safeText.isNotBlank()) {
            getSharedPreferences("local_screen_context", MODE_PRIVATE)
                .edit()
                .putString("latest_text", safeText)
                .putLong("captured_at", System.currentTimeMillis())
                .apply()
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, output: MutableList<String>, depth: Int) {
        if (node == null || depth > 12 || output.size >= 80) return
        val className = node.className?.toString().orEmpty()
        val isInput = className.contains("EditText", ignoreCase = true) ||
            node.isPassword || node.isEditable
        if (!isInput) {
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(output::add)
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(output::add)
        }
        for (index in 0 until node.childCount) {
            collectText(node.getChild(index), output, depth + 1)
        }
    }

    private fun looksSensitive(value: String): Boolean {
        val text = value.lowercase()
        return text.contains("password") || text.contains("验证码") ||
            text.contains("verification code") || text.contains("信用卡") ||
            text.contains("银行卡")
    }

    override fun onInterrupt() = Unit
}