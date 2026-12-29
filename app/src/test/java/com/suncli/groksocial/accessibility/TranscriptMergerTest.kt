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
}
