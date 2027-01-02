package com.suncli.groksocial.accessibility

import org.junit.Assert.*
import org.junit.Test
import com.suncli.groksocial.accessibility.ForegroundPolicy.Active

class ForegroundPolicyTest {
    @Test fun chineseOcrSpacing(){
        assertEquals("今天 AI 2 3 吃饭",ChatFrame.normalize("今 天 AI 2 3 吃　饭"))
        assertEquals("搜索",ChatFrame.normalize("搜\u200B索"))
    }
    private val front=ForegroundPolicy.Evidence(2,true,true,false,Active.IME,true,false,false)
    private fun pick(e:ForegroundPolicy.Evidence)=ForegroundPolicy.decide(e)
    @Test fun colorOsIme(){ assertEquals("top",pick(front)) }
    @Test fun overlayAndBars(){
        assertEquals("top",pick(front.copy(owner=Active.OWN_OVERLAY)))
        assertEquals("top",pick(front.copy(owner=Active.SYSTEM_BAR)))
        assertEquals("panel",pick(front.copy(blocked=true)))
    }
    @Test fun unavailableTop(){
        assertEquals("no-root",pick(front.copy(hasRoot=false)))
        assertEquals("active",pick(front.copy(hasRoot=false,owner=Active.SAME,sameRoot=true)))
    }
    @Test fun noBackgroundFallback(){
        assertEquals("conflict",pick(front.copy(owner=Active.CONFLICT)))
        assertEquals("no-focus",pick(front.copy(focused=false)))
        assertEquals("bounds",pick(front.copy(visible=false)))
        assertEquals("no-app",pick(front.copy(appCount=0)))
        assertFalse(ForegroundPolicy.permitted("other","own",false))
        assertFalse(ForegroundPolicy.permitted("own","own",true))
        assertFalse(ForegroundPolicy.permitted("com.android.systemui","own",true))
        assertTrue(ForegroundPolicy.permitted("other","own",true))
    }
    @Test fun windowChanged(){
        val a=FrameTarget("synthetic",3,1000,1800,1100,2)
        assertNotEquals(a,a.copy(id=4));assertNotEquals(a,a.copy(pkg="other"));assertNotEquals(a,a.copy(revision=3))
    }
    private val title=ChatFrame.Line("标题甲",430,60,570,110)
    private val left=ChatFrame.Line("第一条",100,360,420,410)
    private val right=ChatFrame.Line("第二条",600,540,900,585)
    private val bar=ChatFrame.Line("发送",820,930,940,980)
    private fun read(vararg v:ChatFrame.Line,area:ChatFrame.Area=ChatFrame.Area.AUTO)=ChatFrame.evaluate(v.toList(),1000,1000,area)
    @Test fun sparseTreeWithIme(){
        assertFalse(WeChatChatWindowDetector.classify(WeChatChatWindowDetector.Signals(false,false,false,keyboardVisible=true)).isConversation)
        assertTrue(read().rows.isEmpty())
        assertTrue(read(title,bar).rows.isEmpty())
        assertEquals(listOf("对方：第一条","我：第二条"),read(title,left,right,bar).rows)
    }
    @Test fun titleMissingRequiresExplicitBand(){
        assertEquals("no-title",read(left,right,bar).reason)
        assertEquals(2,read(left,right,bar,area=ChatFrame.Area.MIDDLE).rows.size)
        assertTrue(read(left,right,area=ChatFrame.Area.MIDDLE).rows.isEmpty())
    }
    @Test fun excludeSearchAndContacts(){
        for(text in listOf("搜索","通讯录","支付密码","搜索聊天记录")){
            assertTrue(read(title.copy(text=text),left,right,bar,area=ChatFrame.Area.MIDDLE).rows.isEmpty())
        }
    }
    @Test fun noKeyboardRows(){
        assertEquals(2,read(title,left,right,bar,right.copy(t=1001,b=1020)).rows.size)
    }
}
