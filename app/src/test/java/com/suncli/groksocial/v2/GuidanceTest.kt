package com.suncli.groksocial.v2
import org.junit.Assert.*
import org.junit.Test
class GuidanceTest {
    private val yes=Guidance.Options(level=2,stage=2,adult=true,intimacy=true)
    private fun decide(x:String,o:Guidance.Options=yes)=Guidance.decide(listOf("我：我舍不得走","对方："+x),o)!!
    @Test fun toneAndBoundaries(){
        val s="刚才怎么没亲我呀"
        assertEquals(3,(0..2).map{decide(s,yes.copy(level=it)).replies.first()}.distinct().size)
        assertTrue(decide(s).warning.isEmpty())
        for(o in listOf(yes.copy(adult=false),yes.copy(intimacy=false),yes.copy(group=true),yes.copy(paused=true),yes.copy(stage=4)))
            assertFalse(decide(s,o).replies.any{it.contains("吻")})
        assertTrue(decide("先别聊这个了，有点尴尬").next.contains("重启"))
        assertTrue(decide("别联系我了").replies.isEmpty())
        assertNull(Guidance.decide(listOf("对方：喜欢你","我：好"),yes))
        assertNull(Guidance.decide(listOf("未知：喜欢你"),yes))
    }
    @Test fun moneyIsIndependent(){
        assertTrue(decide("先给我刷个礼物我就亲你").warning.contains("付费"))
        assertTrue(decide("把验证码发我").warning.isNotBlank())
        assertTrue(decide("跟你聊天还挺有意思").warning.isBlank())
    }
    @Test fun switchingAndFingerprint(){
        val a=ConversationSnapshot.from("对方：你好","a")
        assertNotEquals(a.fingerprint,ConversationSnapshot.from("对方：你好","b").fingerprint)
        assertNotEquals(a.fingerprint,ConversationSnapshot.from("我：你好","a").fingerprint)
        assertEquals(a.fingerprint,ConversationSnapshot.from("对方：你好  ","a").fingerprint)
    }
}