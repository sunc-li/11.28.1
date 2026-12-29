package com.suncli.groksocial.ai
import org.junit.Assert.*
import org.junit.Test
class HistoryOcrSupplementTest {
 @Test fun enrichDoesNotAppendOrGuess() {
   val input=listOf(HistoryMessage("对方","我今天很开心"),HistoryMessage("我","好的"),HistoryMessage("我","好的"))
   val output=ChatHistoryCore.enrichVisibleTimes(input,listOf(HistoryMessage("对方","我今天很开心","昨天 19:20"),HistoryMessage("我","好的","昨天 19:20"),HistoryMessage("未知","其他内容","昨天")))
   assertEquals(input.size,output.size)
   assertEquals("昨天 19:20",output.first().visibleTime)
   assertEquals("",output[1].visibleTime)
   assertEquals("",output[2].visibleTime)
 }
}