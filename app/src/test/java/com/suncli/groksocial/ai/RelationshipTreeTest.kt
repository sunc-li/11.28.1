package com.suncli.groksocial.ai

import org.junit.Assert.*
import org.junit.Test
import com.suncli.groksocial.ai.RelationshipRoadmap.Phase

class RelationshipTreeTest {
    @Test fun allStagesHaveUniqueConcreteBranches() {
        assertTrue(RelationshipTree.branches.size >= 35)
        assertEquals(RelationshipTree.branches.size, RelationshipTree.branches.map { it.id }.toSet().size)
        Phase.entries.forEach { assertTrue(RelationshipTree.forPhase(it).size >= 3) }
    }
    @Test fun onlyKnownIncomingTextIsEvidence() {
        assertNull(RelationshipTree.choose(Phase.INTEREST, "未知：我喜欢你\n我：我有好感"))
        assertEquals("interest-unclear", RelationshipTree.choose(Phase.INTEREST, "对方：我还不确定")?.id)
    }
    @Test fun oldContextNeverOverridesLatestIncoming() {
        val chosen = RelationshipTree.choose(Phase.DATE, "对方：想见面\n我：你哪天有空\n对方：我周末没空")
        assertEquals("date-schedule", chosen?.id)
    }
}
