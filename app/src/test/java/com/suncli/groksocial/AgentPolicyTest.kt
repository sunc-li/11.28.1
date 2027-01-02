package com.suncli.groksocial

import org.junit.Assert.*
import org.junit.Test

class AgentPolicyTest {
    @Test fun profile() {
        val keys=listOf("core","confirmed","seen","state","pending","history","task")
        val sample=keys.associateWith { "synthetic-"+it }
        val values=AgentPolicy.validate(1,"成长训练",sample+("extra" to "ignored"))
        assertEquals(sample,values)
        assertEquals(values,AgentPolicy.validate(1,"分析",values))
        assertTrue(runCatching { AgentPolicy.validate(1,"分析",sample-"state") }.isFailure)
        assertTrue(runCatching { AgentPolicy.validate(2,"分析",sample) }.isFailure)
        assertTrue(runCatching { AgentPolicy.validate(1,"无效",sample) }.isFailure)
        assertTrue(runCatching { AgentPolicy.validate(1,"分析",sample+("core" to 1)) }.isFailure)
        val blank=keys.associateWith { "" }
        assertFalse(AgentPolicy.prompt("分析",AgentPolicy.validate(1,"分析",blank),"","","测试",false).contains("synthetic"))
    }
    @Test fun isolated() {
        val p=AgentPolicy.prompt("分析",mapOf("confirmed" to "测试偏好"),"未知：甲","上一轮","比较两种方案",true)
        assertTrue(p.contains("未知：甲") && p.contains("证据") && p.contains("测试偏好"))
        assertFalse(AgentPolicy.prompt("私下拟稿",emptyMap(),"","","婉拒",true).contains("甲"))
    }
    @Test fun recent() {
        AgentPolicy.modes.forEach {
            val p=AgentPolicy.prompt(it,emptyMap(),"旧".repeat(300)+"最新","","测试",true)
            assertTrue(p.contains(it) && p.contains("最新") && !p.contains("旧".repeat(151)))
        }
    }
}
