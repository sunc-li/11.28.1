package com.suncli.groksocial.ai

import org.junit.Assert.*
import org.junit.Test

class RelationshipRoadmapTest {
    @Test fun beliefNotDeterminedByMessageCount() {
        val guidance = RelationshipRoadmap.evaluate("初识", "我：你好\n对方：你好\n我：今天怎么样\n对方：挺好")
        assertEquals(RelationshipRoadmap.Phase.INTRODUCTION, guidance.phase)
        assertTrue(guidance.evidence.contains("不等于好感"))
    }
    @Test fun respectFriendshipAndRejection() {
        val guidance = RelationshipRoadmap.evaluate("表达好感", "我：想进一步认识\n对方：我只想做朋友")
        assertEquals(RelationshipRoadmap.Phase.PAUSE, guidance.phase)
        assertTrue(guidance.recommendation.contains("尊重"))
    }
    @Test fun unknownAttributionDoesNotMoveStage() {
        val guidance = RelationshipRoadmap.evaluate("初识", "未知：我也喜欢你")
        assertEquals(RelationshipRoadmap.Phase.INTRODUCTION, guidance.phase)
        assertTrue(guidance.evidence.contains("没有可确认"))
    }
    @Test fun relationshipRequiresMutualAgreement() {
        assertTrue(RelationshipRoadmap.step(RelationshipRoadmap.Phase.DEFINE).advanceWhen.contains("双方明确同意"))
    }
}
