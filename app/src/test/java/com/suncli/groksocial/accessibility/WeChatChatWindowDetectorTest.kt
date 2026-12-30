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
}
