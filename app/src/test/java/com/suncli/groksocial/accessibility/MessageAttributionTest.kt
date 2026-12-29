package com.suncli.groksocial.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageAttributionTest {
    @Test
    fun rightAlignedBubbleIsMe() {
        val result = MessageAttribution.classify(720, 1040, 1080)
        assertEquals(MessageAttribution.Sender.ME, result.sender)
    }

    @Test
    fun leftAlignedBubbleIsOther() {
        val result = MessageAttribution.classify(40, 420, 1080)
        assertEquals(MessageAttribution.Sender.OTHER, result.sender)
    }

    @Test
    fun centeredBubbleRemainsUnknown() {
        val result = MessageAttribution.classify(280, 800, 1080)
        assertEquals(MessageAttribution.Sender.UNKNOWN, result.sender)
    }

    @Test
    fun explicitSemanticHintOverridesGeometry() {
        val result = MessageAttribution.classify(40, 420, 1080, "outgoing_message")
        assertEquals(MessageAttribution.Sender.ME, result.sender)
    }

    @Test
    fun allowListIncludesOnlySupportedPackages() {
        assertEquals(ChatAppAdapter.WECHAT, ChatAppAdapter.resolve("com.tencent.mm"))
        assertEquals(ChatAppAdapter.QQ, ChatAppAdapter.resolve("com.tencent.mobileqq"))
        assertEquals(ChatAppAdapter.QQ, ChatAppAdapter.resolve("com.tencent.tim"))
        assertEquals(ChatAppAdapter.DOUYIN, ChatAppAdapter.resolve("com.ss.android.ugc.aweme"))
        assertEquals(null, ChatAppAdapter.resolve("com.example.other"))
    }
}
