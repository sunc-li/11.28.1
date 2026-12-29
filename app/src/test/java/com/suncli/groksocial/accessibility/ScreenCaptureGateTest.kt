package com.suncli.groksocial.accessibility
import org.junit.Assert.*
import org.junit.Test
import com.suncli.groksocial.ai.ChatHistoryStore

class ScreenCaptureGateTest {
    @Test fun systemPermissionAloneNeverReads() {
        ScreenCaptureGate.disable()
        ScreenCaptureGate.setExpanded(true)
        assertFalse(ScreenCaptureGate.canRead())
        ScreenCaptureGate.enable()
        assertTrue(ScreenCaptureGate.allowsAnalysis())
        ScreenCaptureGate.setExpanded(false)
        assertFalse(ScreenCaptureGate.canRead())
        ScreenCaptureGate.disable()
    }
    @Test fun historyAllowsOnlyExplicitLocalCapture() {
        ScreenCaptureGate.disable()
        ScreenCaptureGate.enable()
        ScreenCaptureGate.setExpanded(false)
        assertTrue(ChatHistoryStore.start(ChatHistoryStore.Scope("com.tencent.mm","test")))
        ScreenCaptureGate.pauseForHistory()
        assertTrue(ScreenCaptureGate.canRead())
        assertFalse(ScreenCaptureGate.allowsAnalysis())
        ChatHistoryStore.stopIfDifferent(ChatHistoryStore.Scope("com.tencent.mm","other"))
        assertFalse(ScreenCaptureGate.canRead())
        ScreenCaptureGate.setExpanded(true)
        assertFalse(ScreenCaptureGate.allowsAnalysis())
        ScreenCaptureGate.resumeLive()
        assertTrue(ScreenCaptureGate.allowsAnalysis())
        ScreenCaptureGate.disable()
    }
}