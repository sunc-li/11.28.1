package com.suncli.groksocial.v2

data class ConversationSnapshot(val platform:String,val person:String,val generation:Int,
    val rows:List<String>,val capturedAt:Long) {
    val fingerprint = java.util.UUID.nameUUIDFromBytes((listOf(platform,person)+rows.takeLast(12).map { it.trim().replace(Regex("\\s+")," ") }).joinToString("\u0000").toByteArray()).toString()
    companion object {
        fun from(raw:String, id:String="", generation:Int=0) = ConversationSnapshot(
            raw.lineSequence().firstOrNull{it.startsWith("[聊天应用包名] ")}?.substringAfter("] ").orEmpty(),
            id, generation, raw.lines().filter{it.startsWith("我：")||it.startsWith("对方：")||it.startsWith("未知：")}.takeLast(40),System.currentTimeMillis())
    }
}

object Guidance {
    val levels = listOf("保守","平衡","奔放")
    val stages = listOf("初识","熟悉","暧昧","确认关系","冷却")
    data class Options(val level:Int=1,val stage:Int=0,val adult:Boolean=false,val intimacy:Boolean=false,
        val risks:Boolean=true,val mood:String="自然",val paused:Boolean=false,val group:Boolean=false)
    data class Advice(val reason:String,val replies:List<String>,val next:String="",val warning:String="") {
        fun display():String = buildString {
            if(warning.isNotEmpty()) appendLine("风险提醒："+warning)
            appendLine("局势判断："+reason)
            replies.take(3).forEachIndexed { i,v -> appendLine(listOf("首选回复","轻松备选","直接备选")[i]+"："+v) }
            if(next.isNotBlank()) appendLine("节奏建议："+next)
            appendLine("一句话拆解："+reason)
        }
    }
    private fun String.hits(vararg words:String) = words.any { contains(it) }
    fun group(name:String)=name.contains("群聊") || Regex("[（(]\\d+[）)]$").containsMatchIn(name.trim())
    fun decide(rows:List<String>, o:Options):Advice? {
        val last=rows.lastOrNull() ?: return null
        if(!last.startsWith("对方：")) return null
        val x=last.substringAfter("：").trim()
        val past=rows.dropLast(1).takeLast(10)
        val before=past.filter{it.startsWith("对方：")}.joinToString(" ")
        val money=x.hits("发个码","验证码","转账给我","帮我转账","借我钱","给我转","银行卡号","扫码付款","投资群","稳赚","账号密码","发红包","充值返利","点这个链接")
        val gifts=x.hits("刷个礼物","刷礼物","送礼物","给我刷","送个礼物","上个舰长","开个守护","刷个火箭","给我打赏")
        if(money || gifts) {
            val repeat=before.hits("转账","刷礼物","给我刷","充值","红包","打赏")
            val warn=if(!o.risks) "" else if(money) "涉及资金、账号或外部链接，先独立核实，不发送验证码。"
                else (if(repeat) "近期多次提到消费。" else "")+"涉及礼物或付费互动，单凭这句话不能认定诈骗。"
            return Advice(if(money)"先确认对方具体要你做什么。" else "先说清是否接受付费互动。",
                if(money)listOf("这事我得先核实一下。","账号和验证码我不分享。","我先不操作，有事我们直接通话确认。")
                else listOf("我想随便聊聊，就不刷礼物了。","不送礼物也能聊吗？","付费陪聊我就不参加了。"),warning=warn)
        }
        if(x.hits("别联系","别再找","不要联系","别发了")) return Advice("对方明确要求停止联系。",emptyList(),"不用再回复。")
        val stop=listOf("不要再","不太想","不想亲密","不想接吻","不想牵","不想靠近","别聊","不舒服","别这样","不想聊","不想说","别撩","尴尬","先别","不喜欢这样","别碰","不要这样","换个话题","慢一点","不想继续","别亲","不要亲","不想亲","别抱","不想抱")
        if(stop.any{x.contains(it)}) return Advice("对方想收住这个话题。",listOf("好，我们换个话题。","明白，刚才我有点急了。","嗯，不聊这个了。"),"等对方主动重启，不追问。")
        if(x.hits("累死","好累","烦死","被领导","委屈","难过","失眠","压力好大","心情不好")) {
            val key=when { x.contains("领导")->"被领导说了确实不好受。";x.contains("失眠")->"又睡不着了啊。";x.contains("累")->"今天这么累啊。";else->"听起来今天挺不顺的。" }
            return Advice("先接住她说的具体感受，给她选择。",listOf(key+if(o.mood=="简短")"咋啦？" else "想跟我说说吗？","你想吐槽还是想一起想办法？","要不先歇会儿，想说了我就听。"))
        }
        val kiss=x.hits("亲我","亲你","亲一下","接吻","吻我","吻你","抱我","抱你","抱抱","牵手","主动一点","你主动","我主动","你来主动","想靠近")
        val mutual=past.any{it.startsWith("我：") && it.hits("喜欢","心动","牵手","主动","抱","想你","舍不得","靠近","亲你","约会","见你","脸红")}
        val blocked=o.paused || stop.any{before.contains(it)} || o.group || !o.adult || !o.intimacy || o.stage !in 1..3 ||
            (before+" "+x).hits("未成年","初中","高中","未满18","17岁","16岁","十五岁","十七岁","喝醉","不愿意")
        if(kiss) {
            if(blocked||!mutual||x.hits("没说要","不可以","不想","不许","怎么能","喝多","开玩笑","别当真","不需要","不喜欢","拒绝","不能")) return Advice("先听清对方的意思，不预设亲密意愿。",
                listOf("你是认真的，还是在逗我呀？","咱们慢慢来吧。","我希望我们俩都觉得自在。"),"先确认彼此的节奏。")
            val lines=when {
                x.contains("主动")->listOf("两个人都自在的时候最好。","我喜欢你主动一点，你呢？","我喜欢你先靠近，剩下那一步我想主动。你喜欢这样吗？")
                x.hits("抱","牵手","靠近")->listOf("听你这么说我有点脸红了。","那下次见面，我能靠近你一点吗？","我也想靠近你。下次见面，先抱一下好不好？")
                else->listOf("说实话，那会儿我有点害羞。","心动了，没好意思问你。","我确实想吻你。下次见面，我可以先问问你吗？")
            }
            val level=minOf(o.level.coerceIn(0,2),if(o.stage==1)1 else 2)
            return Advice("双方都表达了靠近的意愿，可以坦白感受。", (listOf(lines[level])+lines.take(level).reversed()+listOf("那一刻你在想什么？","我想听听你的想法。")).distinct().take(3),"可以聊聊谁更喜欢主动。见面时再确认意愿。")
        }
        if(x.hits("喜欢你","想你了","想我没","想我吗","有点心动","想见你","聊天还挺有意思","撩我","你好帅","你好看")) {
            val mood=if(o.paused||o.group||o.stage==4||stop.any{before.contains(it)})0 else o.level.coerceIn(0,2)
            val reply=when(mood){0->"听你这么说还挺开心的。";1->"有点心动了，你是不是故意的？";else->"我也对你有好感。周末想约你见面，你愿意吗？"}
            return Advice("对方在表达关注，按自己的真实感受回应。",listOf(reply,"你这么说我都笑了。","跟你聊天我也很开心。"),"别把玩笑当成确定的承诺。")
        }
        if(o.group) return Advice("群聊仅作普通交流参考。",emptyList(),"先确认消息是在问你。")
        return null
    }
    fun safe(text:String)=text.length in 1..140 && !text.hits("作为AI","感谢你告诉我","收到，我先不占用","脑容量","我是人工智能","作为一个AI","首选回复：","【","[","验证码发给我","转账给我")
}
