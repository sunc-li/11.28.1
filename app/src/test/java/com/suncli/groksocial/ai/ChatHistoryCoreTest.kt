package com.suncli.groksocial.ai
import org.junit.Assert.*
import org.junit.Test

class ChatHistoryCoreTest {
    private fun m(text: String, t: String = "") = HistoryMessage("对方", text, t, 1L)
    @Test fun visibleLabelsDoNotInventDates() {
        assertTrue(ChatHistoryCore.isVisibleTimeLabel("11月10日 下午3:20"))
        assertTrue(ChatHistoryCore.isVisibleTimeLabel("昨天 18:01"))
        assertFalse(ChatHistoryCore.isVisibleTimeLabel("下午有空吗"))
    }
    @Test fun overlapMergesAndRetainsTime() {
        val a = listOf(m("最初一条"), m("第二条聊天内容"), m("第三条聊天内容"))
        val b = listOf(m("第二条聊天内容", "昨天 18:01"), m("第三条聊天内容"), m("第四条聊天内容"))
        val merged = ChatHistoryCore.merge(a,b)
        assertEquals(4, merged.messages.size)
        assertEquals(1, merged.added)
        assertEquals("昨天 18:01", merged.messages[1].visibleTime)
        assertFalse(merged.gap)
    }
    @Test fun visibleGapIsNotInvented() {
        val a = listOf(m("第一段"),m("第二条"))
        val b = listOf(m("完全不同的可见消息"))
        val merged = ChatHistoryCore.merge(a,b)
        assertTrue(merged.gap)
        assertTrue(merged.messages.last().gapBefore)
        assertEquals("",merged.messages.last().visibleTime)
    }
    @Test fun identicalTextOnDifferentVisibleDatesIsPreserved() {
        val a = listOf(m("这是一条完全相同的聊天内容", "11月10日"))
        val b = listOf(m("这是一条完全相同的聊天内容", "11月11日"))
        assertEquals(2, ChatHistoryCore.merge(a,b).messages.size)
    }
    @Test fun noAttributionNoStageAndExplicitBoundaryStops() {
        assertEquals("信息不足", ChatHistoryCore.review(listOf(HistoryMessage("未知","我也喜欢你"))).phaseCandidate)
        assertTrue(ChatHistoryCore.review(listOf(m("我只想做朋友"))).phaseCandidate.contains("暂停"))
    }
}
