package com.suncli.groksocial.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachReplyContractTest {
    @Test fun inlineOptionsAreSeparate(){
        assertEquals(listOf("想吃火锅","烧烤也行","你挑吧"), CoachReplyContract.replyOptions("局势判断：晚餐；**首选回复：**想吃火锅；轻松备选：烧烤也行 直接备选:你挑吧"))
    }
    @Test fun headingsFromLocalModelBecomeSendableOptions() {
        val raw = "【局势判断】对方问晚饭\n【首选回复】\n火锅吧，你呢？\n轻松备选：烧烤也不错"
        assertEquals(listOf("火锅吧，你呢？", "烧烤也不错"), CoachReplyContract.replyOptions(raw))
    }
    @Test fun placeholdersNeverBecomeOneTapReplies() {
        assertTrue(CoachReplyContract.replyOptions("首选回复：我准备吃[真实安排]").isEmpty())
    }
    @Test fun latestMessageSurvivesSmallContextBudget() {
        val raw = "对方：过年回不回家\n我：还没决定\n对方：你晚上准备吃啥，川菜火锅还是烧烤？"
        val compact = CoachReplyContract.recentChat(raw, 28)
        assertTrue(compact.endsWith("川菜火锅还是烧烤？"))
        assertTrue(!compact.contains("过年回不回家"))
    }
    @Test fun dinnerOptionsComeFromLatestMessage() {
        assertEquals(listOf("川菜", "火锅", "烧烤"), CoachReplyContract.mealChoices("你打算吃啥，川菜火锅还是烧烤？"))
    }
}
