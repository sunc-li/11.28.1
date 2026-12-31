package com.suncli.groksocial.ai

import org.junit.Assert.*
import org.junit.Test

class CommunicationCoachTest {
    @Test fun giftRequestRespectsAutonomy() {
        val scene = CommunicationCoach.detect("周末给我买一束花")
        assertEquals(CommunicationCoach.Scene.MONEY_REQUEST, scene)
        val advice = CommunicationCoach.advice(scene)
        assertTrue(advice.assessment.contains("不能判断"))
        assertTrue(advice.rhythm.contains("预算"))
    }
    @Test fun emotionAndRelationshipQuestionsHaveDifferentPrompts() {
        assertEquals(CommunicationCoach.Scene.RELATIONSHIP_VIEW, CommunicationCoach.detect("你怎么看待感情？"))
        assertEquals(CommunicationCoach.Scene.EMOTIONAL_DISCLOSURE, CommunicationCoach.detect("我很委屈"))
        assertEquals(CommunicationCoach.Scene.MISUNDERSTANDING, CommunicationCoach.detect("你不关心我"))
        assertNotEquals(CommunicationCoach.advice(CommunicationCoach.Scene.CONFLICT).question,
            CommunicationCoach.advice(CommunicationCoach.Scene.RELATIONSHIP_VIEW).question)
    }
    @Test fun unknownRequiresClarification() {
        assertEquals(CommunicationCoach.Scene.GENERAL, CommunicationCoach.detect("今天有一件事"))
        assertTrue(CommunicationCoach.practiceFallback("今天有一件事").contains("信息还不够"))
    }
}
