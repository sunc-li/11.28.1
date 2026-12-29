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
}