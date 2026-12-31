package com.suncli.groksocial.ai

import com.suncli.groksocial.ai.RelationshipRoadmap.Phase

/** Concrete branching scenarios. Triggers identify topics, not hidden feelings. */
object RelationshipTree {
    data class Branch(val id: String, val phase: Phase, val title: String,
                      val question: String, val reply: String, val next: String, val cues: List<String>)
    private fun b(id: String, phase: Phase, title: String, q: String, r: String, next: String, vararg cues: String) =
        Branch(id, phase, title, q, r, next, cues.toList())
    val branches = listOf(
        b("intro-hello",Phase.INTRODUCTION,"第一次打招呼","从哪件真实的共同事情开始？","你好，刚好看到你说的这个，我还挺感兴趣。","对方愿意回应再继续；不回复不反复催。","你好","嗨","哈喽"),
        b("intro-common",Phase.INTRODUCTION,"共同兴趣","她主动提到了哪个兴趣？","原来你也喜欢这个，你是怎么开始的？","根据对方真实兴趣延续，不伪造相同经历。","兴趣","爱好","喜欢看"),
        b("intro-self",Phase.INTRODUCTION,"真实介绍自己","愿意透露哪些基本信息？","我平时主要忙工作，也会找点自己喜欢的事情放松。","只说符合自己的事实，不塑造虚假财富或职业。","你是做什么","你做什么","介绍一下","在哪里工作"),
        b("intro-brief",Phase.INTRODUCTION,"简短或暂未回应","是信息不足还是对方明确不想聊？","不用急着回，你有空的时候再说。","短回复不等于冷淡；避免连续追问。","嗯","哦","忙","晚点"),
        b("intro-space",Phase.INTRODUCTION,"对方暂时没有时间","是否有双方都方便的交流机会？","你先忙你的，等方便再聊。","把时间留给自己，不用等待或惩罚对方。","上班","没空","在忙"),
        b("know-life",Phase.GETTING_TO_KNOW,"生活与兴趣","对方生活中最投入的事情是什么？","你平时做这件事的时候，最喜欢哪部分？","有来有往时分享自己的真实生活。","平时","周末","喜欢"),
        b("know-values",Phase.GETTING_TO_KNOW,"价值观与相处方式","彼此看重什么，相处是否舒服？","我挺好奇，你觉得跟一个人相处最重要的是什么？","表达自己的实际观点，不迎合到失去边界。","价值观","重要","相处"),
        b("know-direction",Phase.GETTING_TO_KNOW,"认识方向是否一致","对方是在认识朋友还是愿意考虑恋爱？","我想认真认识人，不急着下结论。你更倾向于怎样的认识方式？","尊重对方不确定、友情或明确恋爱意愿。","朋友","认识你","了解你"),
        b("know-reciprocity",Phase.GETTING_TO_KNOW,"双向了解","有没有互相主动提问、分享或倾听？","你问的这个我也挺想聊，我也想听听你的看法。","只观察事实，不将回应速度或频率当作好感概率。","你呢","怎么看","你的想法"),
        b("know-boundaries",Phase.GETTING_TO_KNOW,"隐私和个人节奏","哪些事情暂时不想透露？","这个我想熟一点再谈，不过现在可以聊些别的。","允许双方拒绝问题，必要时换话题。","不方便说","隐私","不想说"),
        b("fit-purpose",Phase.COMPATIBILITY,"交往目标","你们想寻找的关系是不是一致？","我希望认真认识一个人，也想知道你目前更期待什么。","不同意图应如实说明，不以暧昧替代明确选择。","交往","恋爱","认真","关系"),
        b("fit-lifestyle",Phase.COMPATIBILITY,"现实生活节奏","工作、距离和日常时间是否合适？","你习惯怎样安排工作和生活？我也想分享我的情况。","具体商量如何相处，不将忙碌脑补为不爱。","距离","工作","作息","时间"),
        b("fit-values",Phase.COMPATIBILITY,"价值观与原则","哪些价值观对你很重要，哪里可以商量？","我有些比较看重的原则，也想听听你在意的部分。","有差异就坦诚谈，不假装相同以获取好感。","原则","价值观","三观","看法"),
        b("fit-needs",Phase.COMPATIBILITY,"期待与能提供的支持","双方分别希望被怎样对待？","我想知道你遇到不开心的事时，更希望我怎么回应。","按真实能力承担，不承诺无法持续的付出。","期待","希望","关心","支持"),
        b("fit-different",Phase.COMPATIBILITY,"发现不合适或不确定","是合理差异，还是触碰重要边界？","我们有些想法可能不同，我希望先坦诚聊清楚，不勉强彼此。","允许双方重新评估，或礼貌结束。","不合适","不同","不一样","分歧"),
        b("interest-say",Phase.INTEREST,"表达真实好感","你喜欢的是对方哪个真实特点？","跟你相处我觉得挺自在，想再多了解你一些。","只表达自己的意愿，不把好感当成对方的义务。","喜欢","好感","聊得来"),
        b("interest-check",Phase.INTEREST,"确认对方意愿","对方是否也愿意继续认识？","我想往更认真了解彼此的方向走，你觉得呢？","明确回应才进入下一步；模糊回应先不升级。","怎么想","进一步","认真了解"),
        b("interest-unclear",Phase.INTEREST,"回应模糊","哪些事情其实还没有说清楚？","我不想替你猜答案，你可以按自己的节奏想一想。","允许不确定，别通过冷淡和嫉妒测试对方。","再看看","不知道","不确定","慢慢来"),
        b("interest-friends",Phase.INTEREST,"朋友还是恋爱","对方是否明确只想做朋友？","我明白你的意思，也尊重你想保持的关系。","若想法不同可决定友好相处或礼貌退出，不再劝说。","只想做朋友","当朋友","朋友就好"),
        b("interest-pace",Phase.INTEREST,"表达频率和亲密节奏","彼此多快、多常交流才觉得舒服？","我喜欢跟你聊，但也不希望你有必须马上回复的压力。","不以回复间隔判断忠诚，有需要就直接谈。","回复","聊天频率","节奏"),
        b("date-plan",Phase.DATE,"低压力邀请","什么活动、什么时候适合双方？","这周有空的话，要不要找个地方喝咖啡或散步？","具体邀请一次，给对方自由拒绝。","见面","约","咖啡","吃饭"),
        b("date-schedule",Phase.DATE,"协调时间","是真实日程冲突还是尚不想见？","没关系，你哪天方便就提前告诉我；不方便也可以直说。","只在双方都愿意时再约，不连续追问。","时间","周末","改天","没空"),
        b("date-boundary",Phase.DATE,"会面安全与舒适","公共场合、交通和时间是否都合适？","我们可以选个彼此都熟悉、方便回家的地方。","尊重个人安排，见面不代表同意亲密或承诺。","地点","哪里见","怎么去"),
        b("date-after",Phase.DATE,"见面后反馈","双方相处感受如何？","今天挺开心的，你觉得相处起来怎么样？","听真实反馈；愿意才安排下次，不要求评价。","今天见面","刚到家","到家","今天开心"),
        b("date-no",Phase.DATE,"拒绝或取消","对方明确拒绝还是临时取消？","好的，我尊重你的安排。以后是否再约都听彼此意愿。","明确拒绝就停止；临时取消也不要求承诺补偿。","不去了","不见","取消","改约"),
        b("define-values",Phase.DEFINE,"对恋爱的期待","双方对稳定关系有什么期待？","如果认真发展，你更希望我们怎么相处？","讨论价值观、边界与时间精力，不用迎合。","恋爱","未来","对象"),
        b("define-intent",Phase.DEFINE,"明确关系意愿","双方是否都想确定恋爱关系？","我确实想认真和你发展，想知道你有没有同样的想法。","仅双方明确同意后才确认。","在一起","确定关系","男女朋友"),
        b("define-exclusive",Phase.DEFINE,"是否排他及信任","如何理解专一与交往边界？","我想先确认我们对这个关系的理解是不是一致。","双方达成约定前不假设排他，不查手机。","专一","排他","其他人","信任"),
        b("define-unsure",Phase.DEFINE,"尚未决定","对方还需要时间还是明确不愿意？","我尊重你还没想好，也想留一点时间给自己考虑。","不施压，也允许自己重新评估。","还没想好","考虑","再等等"),
        b("define-intimacy",Phase.DEFINE,"亲密边界","双方是否愿意、舒服且随时能停止？","我很在意你的感受，有任何不舒服都可以直接告诉我。","亲密并不自动确认关系；尊重明确同意与撤回。","亲密","接吻","身体","界限"),
        b("partner-daily",Phase.PARTNERSHIP,"日常分享与回应","今天双方各有什么需要被听见？","今天有没有什么想跟我聊的？我也有点事情想分享。","鼓励互相倾听，避免只有单向付出。","今天","下班","累"),
        b("partner-time",Phase.PARTNERSHIP,"时间和联系预期","双方需要怎样的独处和陪伴？","我们聊聊平时各自忙的时候，怎样联系才不会有压力。","商议可行的习惯，尊重彼此空间。","陪伴","时间","回消息"),
        b("partner-money",Phase.PARTNERSHIP,"金钱、礼物与边界","双方的预算、期待和意愿是什么？","我愿意对你好，但花钱也想照顾自己的实际能力。","消费不证明爱，不用付出去换安全感。","买","钱","礼物","转账"),
        b("partner-express",Phase.PARTNERSHIP,"表达在乎与需求","哪些关心想让对方知道，自己又需要什么？","我在意你的感受，也想让你知道我自己的想法。","开诚布公，接受不同需求。","在乎","关心","喜欢"),
        b("partner-growth",Phase.PARTNERSHIP,"未来与共同安排","双方对工作、生活和未来有何期待？","我们可以找时间聊聊各自以后想要怎样的生活。","只承诺真实能做到的事。","未来","规划","以后"),
        b("repair-listen",Phase.REPAIR,"先听对方的具体感受","发生了什么，哪些是事实而非推测？","我想先听懂你为什么不舒服，再说我的感受。","听完整再回应；不诊断对方、不争输赢。","难过","委屈","生气"),
        b("repair-clarify",Phase.REPAIR,"解释误会和真实状态","对方把哪句表达误解成什么？","可能我没把话说清楚。我想解释一下当时真正的想法。","尊重对方感受，别否定或要求立刻原谅。","误会","冷淡","不懂"),
        b("repair-own",Phase.REPAIR,"承担自己的责任","自己有哪些具体行为伤害了对方？","这件事我有做得不好的地方，我想认真改一改。","只为真实行为负责，不空头保证或过度道歉。","道歉","对不起","伤害"),
        b("repair-boundary",Phase.REPAIR,"共同讨论边界","哪些事情需要停止，哪些能调整？","我希望我们都能把不舒服的地方说清楚，再决定怎么相处。","接受不同界限；无法一致时允许退出。","边界","不舒服","压力"),
        b("repair-check",Phase.REPAIR,"确认是否愿意修复","双方目前是否想继续交流？","你愿意找个安静的时间再聊聊吗？不愿意我也尊重。","双方自愿时才修复；明确拒绝时进入暂停。","和好","修复","冷静"),
        b("pause-space",Phase.PAUSE,"停止推进","对方是否明确要空间？","明白，我尊重你的意思，不继续打扰。","暂停，不用故意冷落或跟踪。","不联系","别联系","不要"),
        b("pause-friend",Phase.PAUSE,"只接受友情","自己是否真的能接受这样的关系？","我知道你的想法了，我也会认真考虑自己能不能舒服地做朋友。","不把友情当作秘密继续追求的途径。","只想做朋友","朋友"),
        b("pause-exit",Phase.PAUSE,"体面退出","双方意愿不一致，是否该停止追求？","谢谢你愿意坦诚告诉我，我尊重你的选择。","结束时不威胁、不贬低、不重复要求解释。","结束","不愿意","拒绝")
    )
    fun forPhase(phase: Phase): List<Branch> = branches.filter { it.phase == phase }
    data class Plan(val currentTopic: Branch?, val nextTopic: Branch?, val confirmedCount: Int, val totalCount: Int)
    fun plan(phase: Phase, chat: String, confirmed: Set<String>): Plan {
        val options = forPhase(phase)
        val current = choose(phase, chat, confirmed)
        val next = if (phase == Phase.PAUSE) null else current?.takeUnless { it.id in confirmed }
            ?: options.firstOrNull { it.id !in confirmed }
        return Plan(current, next, options.count { it.id in confirmed }, options.size)
    }

    /** Select only the most recent known incoming message, and never infer a score. */
    fun choose(phase: Phase, chat: String, confirmed: Set<String> = emptySet()): Branch? {
        val lastMessage = chat.lineSequence().map { it.trim() }.filter {
            it.startsWith("对方：") || it.startsWith("对方:") ||
                it.startsWith("我：") || it.startsWith("我:") || it.startsWith("未知：") || it.startsWith("未知:")
        }.lastOrNull().orEmpty()
        val latest = if (lastMessage.startsWith("对方：") || lastMessage.startsWith("对方:")) lastMessage.substring(3) else ""
        val candidates = forPhase(phase)
        if (latest.isBlank()) return null
        val matches = candidates.map { branch ->
            branch to branch.cues.filter { cue -> if (cue.length <= 1) latest == cue else cue in latest }.sumOf { it.length }
        }.filter { it.second > 0 }
        return matches.sortedWith(compareByDescending<Pair<Branch,Int>> { it.second }
            .thenBy { it.first.id in confirmed }).firstOrNull()?.first
    }
}
