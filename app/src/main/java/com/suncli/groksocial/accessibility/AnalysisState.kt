package com.suncli.groksocial.accessibility

/**
 * Stable analysis lifecycle values persisted in local preferences.
 * Values are machine-readable; user-facing explanations stay in Chinese UI strings.
 */
object AnalysisState {
    const val IDLE = "idle"
    const val QUEUED = "queued"
    const val LOCAL_RUNNING = "local_running"
    const val LOCAL_READY = "local_ready"
    const val CLOUD_PENDING = "cloud_pending"
    const val COMPLETE_LOCAL = "complete_local"
    const val COMPLETE_LOCAL_FALLBACK = "complete_local_fallback"
    const val COMPLETE = "complete"
    const val FAILED = "failed"
}
