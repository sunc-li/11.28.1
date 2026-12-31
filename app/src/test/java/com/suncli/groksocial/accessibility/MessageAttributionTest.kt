package com.suncli.groksocial.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageAttributionTest {
    @Test fun ambiguousHintsDoNotForceSelf() {
        assertEquals(MessageAttribution.Sender.OTHER,MessageAttribution.classify(40,400,1080,"本人").sender)
        assertEquals(MessageAttribution.Sender.OTHER,MessageAttribution.classify(680,990,1080,"is_sender=false").sender)
        assertEquals(MessageAttribution.Sender.UNKNOWN,MessageAttribution.classify(40,400,1080,"incoming outgoing").sender)
    }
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
