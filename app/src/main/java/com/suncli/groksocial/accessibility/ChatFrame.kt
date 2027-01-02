package com.suncli.groksocial.accessibility

/** In-memory capability. No package, title or recognized message is written to diagnostics. */
data class FrameTarget(val pkg:String,val id:Int,val width:Int,val height:Int,val bottom:Int,val revision:Long)

object ChatFrame {
    enum class Area(val start:Int,val end:Int){ AUTO(15,86), MIDDLE(23,69), LOWER(39,78) }
    data class Line(val text:String,val l:Int,val t:Int,val r:Int,val b:Int)
    data class Result(val reason:String,val rows:List<String> = emptyList())
    private val blocked=Regex("搜索|通讯录|联系人列表|查找聊天|添加朋友|聊天记录|新朋友|付款|验证码|密码|登录|支付|转账|银行卡|联系人管理|^设置$|^发现$|^朋友圈$|search|contacts",RegexOption.IGNORE_CASE)
    // ML Kit may separate Chinese characters with word spaces. Keep Latin and numeric boundaries.
    private val hanSpace=Regex("""(?<=[一-鿿])[\s\p{Z}\u200B]+(?=[一-鿿])""")
    fun normalize(text:String)=hanSpace.replace(text,"").trim()
    fun evaluate(lines:List<Line>,width:Int,height:Int,area:Area):Result {
        if(width<=0 || height<=0 || lines.isEmpty())return Result("blank")
        val safe=lines.map{it.copy(text=normalize(it.text))}.filter{it.l>=0 && it.r<=width && it.t>=0 && it.b<=height && it.text.isNotBlank()}
        if(safe.any{blocked.containsMatchIn(it.text.filterNot(Char::isWhitespace))})return Result("search-or-sensitive")
        val title=safe.any { it.t>=height*.026 && it.b<=height*.15 && (it.l+it.r)/2 in width*25/100..width*75/100 &&
            it.text.length<=36 && it.text.any(Char::isLetter) && it.text !in setOf("消息","微信","聊天信息","返回","抖音","QQ") }
        val bar=safe.any { it.t>height*.80 && (it.text.trim() in setOf("发送","按住说话","表情","语音","输入消息","发消息","发送消息") || it.text.startsWith("说点什么")) }
        val evidence=safe.sortedBy{it.t}.filter {
            it.t>=height*.15 && it.b<=height*(if(bar).80 else .86) && it.l>width*.035 && it.r<width*.965 &&
                it.b-it.t<height*.12 && it.text.length<=300 &&
                ChatBubbleClassifier.ocrLineAllowed(it.text,it.l,it.t,it.r,it.b,width,height,(height*.86).toInt())
        }.map {it to MessageAttribution.classify(it.l,it.r,width).sender}
        val left=evidence.filter{it.second==MessageAttribution.Sender.OTHER}
        val right=evidence.filter{it.second==MessageAttribution.Sender.ME}
        val alternating=left.any{l->right.any{r->l.first.b<r.first.t || r.first.b<l.first.t}}
        if(area==Area.AUTO && !title)return Result("no-title")
        if(!alternating && !(title && bar && evidence.size>=2 && left.isNotEmpty()))return Result("no-bubbles")
        if(!title && !bar && evidence.size<3)return Result("insufficient")
        val rows=evidence.filter{it.first.t>=height*area.start/100 && it.first.b<=height*area.end/100}
            .takeLast(16).map{(line,sender)->sender.label+"："+line.text.trim()}
        if(rows.isEmpty())return Result("empty-region")
        return Result(if(title)"title-chat" else "manual-chat",rows)
    }
}
