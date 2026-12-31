package com.suncli.groksocial.ai

import org.junit.Assert.*
import org.junit.Test

class PersonalMemoryRecallTest {
    @Test fun privateMemoriesNeverEnterSuggestionContext() {
        val memories = listOf(PersonalMemory("a", "感情观", "私人秘密", 1, false),
            PersonalMemory("b", "表达习惯", "我喜欢直接而温和地表达", 2, true))
        val context = PersonalMemoryRecall.forSuggestions(memories, "感情里的表达", 160)
        assertFalse(context.contains("私人秘密"))
        assertTrue(context.contains("温和"))
    }
    @Test fun relevantMemoryOutranksUnrelated() {
        val memories = listOf(PersonalMemory("a", "兴趣与生活", "喜欢跑步", 2, true),
            PersonalMemory("b", "压力与沟通", "着急时说不出口，心里很在乎", 1, true))
        val context = PersonalMemoryRecall.forSuggestions(memories, "着急说不出口", 100)
        assertTrue(context.contains("心里很在乎"))
        assertFalse(context.contains("跑步"))
        assertTrue(context.length <= 100)
    }
    @Test fun interviewHasSpecificFollowUp() {
        assertEquals("成长经历", PersonalMemoryRecall.inferCategory("我小时候住在农村"))
        assertTrue(PersonalMemoryRecall.nextQuestion("压力与沟通").contains("说不出口"))
    }
}
