package com.suncli.groksocial

import org.junit.Assert.*
import org.junit.Test

class AgentPolicyTest {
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
