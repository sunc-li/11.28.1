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

    @Test fun scenarioMatrix(){
        val phrases=listOf("那你为什么没亲我呀","喜欢我主动吗","下次牵手吗","我想抱你","想靠近你","刷个礼物","给我转账","别撩我了","压力好大","我想你了")
        var total=0
        for(i in phrases.indices)for(stage in 0..4)for(level in 0..2)for(adult in listOf(true,false))for(enabled in listOf(true,false)){
            val o=yes.copy(stage=stage,level=level,adult=adult,intimacy=enabled)
            val a=decide(phrases[i],o)
            assertEquals(i==5||i==6,a.warning.isNotEmpty())
            if(!adult||!enabled||stage !in 1..3)assertFalse(a.replies.any{it.contains("吻你")})
            assertEquals(3,a.replies.distinct().size)
            total++
        }
        assertEquals(600,total)
    }
}