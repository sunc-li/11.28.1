package com.suncli.groksocial.accessibility

/** Identity of one observed chat snapshot, retained only while the active chat is unchanged. */
data class CaptureScope(
    val sourcePackage: String,
    val windowId: Int,
    val contact: String,
    val base: String,
    val composerTop: Int,
    val lastBubbleBottom: Int = 0
) {
    companion object {
        fun accepts(frameScope: CaptureScope, currentScope: CaptureScope?, frameAt: Long, now: Long): Boolean =
            frameScope === currentScope && frameAt >= 0L && now >= frameAt && now - frameAt <= 5_000L
    }
}
