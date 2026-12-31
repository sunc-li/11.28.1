package com.suncli.groksocial.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptMergerTest {
    @Test
    fun mergesOcrOnlyMessagesAfterSharedAnchor() {
        val accessibility = "[chat]\n对方：过年回不回家？\n我：还没确定"
        val ocr = "对方：过年回不回家？\n我：还没确定\n对方：你们什么时候放假？"

        val merged = TranscriptMerger.merge(accessibility, ocr)

        assertEquals(
            "[chat]\n对方：过年回不回家？\n我：还没确定\n对方：你们什么时候放假？",
            merged
        )
    }

    @Test
    fun staleOcrTailCannotReplaceNewerAccessibilityMessages() {
        val accessibility = "[chat]\n对方：过年回不回家？\n我：还没确定\n对方：你们什么时候放假？"
        val ocr = "对方：过年回不回家？\n我：还没确定"

        assertEquals(accessibility, TranscriptMerger.merge(accessibility, ocr))
    }

    @Test
    fun unanchoredOcrIsNotBlindlyAppended() {
        val accessibility = "[chat]\n对方：过年回不回家？\n我：还没确定"
        val ocr = "对方：今天吃什么？\n我：随便"

        assertEquals(accessibility, TranscriptMerger.merge(accessibility, ocr))
    }

    @Test
    fun repeatedIdenticalMessagesRemainDistinct() {
        val accessibility = "[chat]\n对方：哈哈\n对方：哈哈"
        val ocr = "对方：哈哈\n对方：哈哈\n对方：后来呢？"

        assertEquals(
            "[chat]\n对方：哈哈\n对方：哈哈\n对方：后来呢？",
            TranscriptMerger.merge(accessibility, ocr)
        )
    }

    @Test fun freshLowerRowsSurviveWithoutAnchor() {
        val chat = "对方：过年回不回家？"
        val screenshot = "我：还不知道\n对方：今天好累"
        assertEquals(chat+"\n对方：今天好累", TranscriptMerger.mergeVisible(chat,screenshot,600,listOf(200,760),900))
        assertEquals(chat, TranscriptMerger.mergeVisible(chat,screenshot,600,listOf(200,920),900))
        assertEquals(chat, TranscriptMerger.mergeVisible(chat,screenshot,600,listOf(200,500),900))
    }
    @Test fun avatarResolvesOnlyOneAlignedSide() {
        val unknown = MessageAttribution.classify(140,860,1000)
        val left = MessageAttribution.Avatar(20,300,120,400)
        val right = MessageAttribution.Avatar(880,300,980,400)
        fun side(vararg a: MessageAttribution.Avatar) = MessageAttribution.withAvatar(unknown,140,860,310,390,1000,a.toList()).sender
        assertEquals(MessageAttribution.Sender.OTHER,side(left))
        assertEquals(MessageAttribution.Sender.ME,side(right))
        assertEquals(MessageAttribution.Sender.UNKNOWN,side(left,right))
        assertEquals(MessageAttribution.Sender.UNKNOWN,side(left.copy(top=100,bottom=200)))
        org.junit.Assert.assertNotEquals(MessageAttribution.correctionKey("wx","甲","好"),MessageAttribution.correctionKey("wx","乙","好"))
    }
}
