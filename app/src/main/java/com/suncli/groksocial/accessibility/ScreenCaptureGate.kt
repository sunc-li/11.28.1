package com.suncli.groksocial.accessibility

import com.suncli.groksocial.ai.ChatHistoryStore

/** An explicit, process-local screen-reading switch. OS permissions alone do not authorize reading. */
object ScreenCaptureGate {
    @Volatile var enabled = false
        private set
    @Volatile var expanded = false
        private set
    @Volatile var historyPaused = false
        private set
    fun enable() { enabled = true }
    fun setExpanded(value: Boolean) { expanded = value }
    fun pauseForHistory() { historyPaused = true }
    fun resumeLive() { ChatHistoryStore.stop(); historyPaused = false }
    fun disable() {
        enabled = false
        historyPaused = false
        ChatHistoryStore.stop()
    }
    fun canRead() = enabled && (expanded || ChatHistoryStore.active() != null)
    fun allowsAnalysis() = canRead() && !historyPaused && ChatHistoryStore.active() == null
}
