package com.suncli.groksocial.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeChatChatWindowDetectorTest {
    @Test fun nonChatPageWithoutBottomComposerIsRejected() {
        val result = WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true)
        )
        assertFalse(result.isConversation)
    }

    @Test fun chatPageWithComposerAndTitleIsAcceptedEvenWhenEmpty() {
        val result = WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(true, true, false)
        )
        assertTrue(result.isConversation)
    }

    @Test fun composerAloneIsNotEnough() {
        val result = WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(true, false, true)
        )
        assertFalse(result.isConversation)
    }

    @Test fun resizedWindowWithKeyboardAcceptsComposerNearVisibleBottom() {
        assertTrue(WeChatChatWindowDetector.composerAtBottom(1080, 1160, 0, 1200, true))
        assertFalse(WeChatChatWindowDetector.composerAtBottom(60, 130, 0, 1200, true))
    }

    @Test fun chatToolbarCanConfirmHiddenEditableNode() {
        assertTrue(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, hasChatToolbar = true)
        ).isConversation)
    }

    @Test fun keyboardAloneCannotConfirmConversation() {
        assertFalse(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, keyboardVisible = true)
        ).isConversation)
        assertTrue(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, keyboardVisible = true, hasMessageSemantics = true)
        ).isConversation)
    }

    @Test fun explicitlyDetectedSearchNeverConfirmsConversation() {
        assertFalse(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(true, true, true, hasChatToolbar = true, hasSearchField = true)
        ).isConversation)
    }

    @Test fun hiddenComposerWithExplicitChatDetailsAndMessageEvidenceIsAccepted() {
        assertTrue(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, hasConversationInfo = true, hasAnyChatControl = true)
        ).isConversation)
        assertFalse(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, hasConversationInfo = true)
        ).isConversation)
        assertFalse(WeChatChatWindowDetector.classify(
            WeChatChatWindowDetector.Signals(false, true, true, hasConversationInfo = true, hasAnyChatControl = true, hasSearchField = true)
        ).isConversation)
    }

    @Test fun genericSearchControlDoesNotCountAsChatToolbar() {
        assertTrue(WeChatChatWindowDetector.toolbarRole("搜索") == null)
        assertTrue(WeChatChatWindowDetector.toolbarRole("切换到按住说话") == "voice")
    }
    @Test fun ocrCanStartWithTitleDetailsAndBottomControlBeforeAnyBubbleIsReadable() {
        val s = WeChatChatWindowDetector.Signals(false, true, false, hasConversationInfo = true, hasAnyChatControl = true)
        assertTrue(WeChatChatWindowDetector.classify(s).isConversation)
        assertFalse(WeChatChatWindowDetector.classify(s.copy(hasSearchField = true)).isConversation)
        assertFalse(WeChatChatWindowDetector.classify(s.copy(hasConversationTitle = false)).isConversation)
        assertFalse(WeChatChatWindowDetector.classify(s.copy(hasAnyChatControl = false)).isConversation)
        assertTrue(WeChatChatWindowDetector.toolbarRole("切换到键盘输入，按钮") == "voice")
        assertTrue(WeChatChatWindowDetector.toolbarRole("表情按钮") == "emoji")
        assertTrue(WeChatChatWindowDetector.toolbarRole("搜索，按钮") == null)
    }

    @Test fun unrelatedOcrNoiseDoesNotChangeEffectiveChat() {
        val chat = "我：到家没\n对方：刚到"
        assertTrue(TranscriptMerger.merge(chat, "未知：杂字") == chat)
    }
    @Test fun explicitlyScopedOcrDoesNotRequireAnEditableComposerOrReadableBubble() {
        val sparse = WeChatChatWindowDetector.Signals(false, true, false, hasConversationInfo = true)
        assertFalse(WeChatChatWindowDetector.classify(sparse).isConversation)
        assertTrue(WeChatChatWindowDetector.permitsScopedOcrFallback(sparse))
        assertTrue(WeChatChatWindowDetector.permitsScopedOcrFallback(sparse.copy(keyboardVisible = true)))
        assertFalse(WeChatChatWindowDetector.permitsScopedOcrFallback(sparse.copy(hasSearchField = true)))
        assertFalse(WeChatChatWindowDetector.permitsScopedOcrFallback(sparse.copy(hasConversationTitle = false)))
        assertFalse(WeChatChatWindowDetector.permitsScopedOcrFallback(sparse.copy(hasConversationInfo = false)))
    }

    @Test fun fallbackCropExcludesComposerAndKeyboardInResizedViewport() {
        org.junit.Assert.assertEquals(948, WeChatChatWindowDetector.fallbackComposerTop(0, 1200, 3f))
        org.junit.Assert.assertNull(WeChatChatWindowDetector.fallbackComposerTop(50, 70, 3f))
    }
}
