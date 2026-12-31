package com.suncli.groksocial.accessibility

import org.junit.Assert.*
import org.junit.Test

class CaptureScopeTest {
    private val scope = CaptureScope("com.tencent.mm", 1, "甲", "对方：你好", 1800)

    @Test fun freshFrameForSameObservationIsAccepted() {
        assertTrue(CaptureScope.accepts(scope, scope, 1000, 2000))
    }
    @Test fun previousContactOrNewSnapshotCannotPublish() {
        assertFalse(CaptureScope.accepts(scope, scope.copy(contact = "乙"), 1000, 2000))
        assertFalse(CaptureScope.accepts(scope, scope.copy(base = "对方：新消息"), 1000, 2000))
        assertFalse(CaptureScope.accepts(scope, null, 1000, 2000))
        assertFalse(CaptureScope.accepts(scope, scope.copy(), 1000, 2000))
    }
    @Test fun expiredFrameIsRejected() {
        assertFalse(CaptureScope.accepts(scope, scope, 1000, 7000))
        assertFalse(CaptureScope.accepts(scope, scope, 2000, 1000))
    }
    @Test fun keyboardResizedComposerDefinesBottomBoundary() {
        assertTrue(ChatBubbleClassifier.ocrLineAllowed("嗯", 100, 500, 160, 550, 1080, 2400, 1500))
        assertTrue(ChatBubbleClassifier.ocrLineAllowed("最新消息", 100, 2000, 400, 2050, 1080, 2400, 2170))
        assertFalse(ChatBubbleClassifier.ocrLineAllowed("草稿", 100, 1520, 400, 1570, 1080, 2400, 1500))
    }
}
