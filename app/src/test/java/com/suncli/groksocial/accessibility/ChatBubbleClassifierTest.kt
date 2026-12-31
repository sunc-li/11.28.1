package com.suncli.groksocial.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBubbleClassifierTest {
    private fun candidate(text: String, top: Int = 400, bottom: Int = 470,
                          left: Int = 100, right: Int = 700, className: String = "android.widget.TextView",
                          clickable: Boolean = false, editable: Boolean = false,
                          descriptionOnly: Boolean = false, path: String = "") =
        ChatBubbleClassifier.Candidate(text, top, bottom, left, right, 1080, 2400,
            className, clickable, editable, descriptionOnly, path)

    @Test fun plusButtonIsRejected() {
        assertFalse(ChatBubbleClassifier.classify(candidate("＋", clickable = true)).accepted)
    }

    @Test fun inputFieldIsRejectedEvenWithText() {
        assertFalse(ChatBubbleClassifier.classify(candidate("正在输入的草稿内容", editable = true)).accepted)
    }

    @Test fun bottomToolbarIsRejected() {
        assertFalse(ChatBubbleClassifier.classify(candidate("更多功能", top = 2100, bottom = 2180)).accepted)
    }

    @Test fun ordinaryBubbleTextInChatBandIsAccepted() {
        assertTrue(ChatBubbleClassifier.classify(candidate("今天下班以后有空吗？")).accepted)
    }

    @Test fun contentDescriptionNeedsMessageAncestry() {
        assertFalse(ChatBubbleClassifier.classify(candidate("打开更多功能", descriptionOnly = true)).accepted)
        assertTrue(ChatBubbleClassifier.classify(candidate("晚上一起吃饭吗", descriptionOnly = true,
            path = "com.tencent.mm:id/message_content")).accepted)
    }

    @Test fun ocrExcludesBottomComposerAndAcceptsBubbleBand() {
        assertFalse(ChatBubbleClassifier.ocrLineAllowed("＋", 900, 2100, 1020, 2200, 1080, 2400))
        assertFalse(ChatBubbleClassifier.ocrLineAllowed("输入消息", 200, 2150, 800, 2210, 1080, 2400))
        assertTrue(ChatBubbleClassifier.ocrLineAllowed("你今天什么时候有空", 100, 500, 700, 570, 1080, 2400))
    }
}