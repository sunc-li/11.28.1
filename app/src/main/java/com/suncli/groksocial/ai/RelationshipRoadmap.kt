package com.suncli.groksocial.ai

/**
 * User-confirmed relationship stage, not a score or prediction of another person's feelings.
 * Each stage describes mutual communication goals and sample language, never automatic escalation.
 */
object RelationshipRoadmap {
    enum class Phase { INTRODUCTION, GETTING_TO_KNOW, COMPATIBILITY, INTEREST, DATE, DEFINE, PARTNERSHIP, REPAIR, PAUSE }
    data class Step(val label: String, val goal: String, val discuss: List<String>,
                    val sample: String, val advanceWhen: String)
    data class Guidance(val phase: Phase, val step: Step, val evidence: String, val recommendation: String)
    val labels = listOf("初识", "熟悉中", "相互了解与适配", "表达好感", "邀约见面", "确认关系", "稳定关系", "关系修复", "需要冷静")

    fun phase(stage: String): Phase = when (stage) {
        "熟悉中", "稳定互动" -> Phase.GETTING_TO_KNOW
        "相互了解与适配" -> Phase.COMPATIBILITY
        "表达好感", "暧昧观察" -> Phase.INTEREST
        "邀约见面" -> Phase.DATE
        "确认关系" -> Phase.DEFINE
        "稳定关系", "亲密关系" -> Phase.PARTNERSHIP
        "关系修复" -> Phase.REPAIR
        "需要冷静" -> Phase.PAUSE
        else -> Phase.INTRODUCTION
    }

    fun step(phase: Phase): Step = when (phase) {
        Phase.INTRODUCTION -> Step("初识", "自然地认识彼此，先确认对方是否愿意交流。",
            listOf("简单真实的自我介绍", "从共同兴趣或具体场景开场", "留一个对方容易回答的问题"),
            "方便的话，想听听你平时喜欢做什么。", "双方都愿意接话或主动分享，才考虑深入了解。")
        Phase.GETTING_TO_KNOW -> Step("熟悉中", "聊到具体生活与价值观，观察双向的了解意愿。",
            listOf("真实生活与兴趣", "关注对方说过的细节", "适度分享自己的观点和沟通偏好"),
            "跟你聊这些还挺自在的，我也想让你多了解一点真实的我。", "双方持续投入、有进一步了解的明确意愿，再表达好感。")
        Phase.COMPATIBILITY -> Step("相互了解与适配", "确认彼此的现实状况、需求、交往意图与界限是否可以协调。",
            listOf("双方交往意图与生活方式", "需要与能够给予的东西", "价值差异和相处边界"),
            "我想了解我们真实的生活方式和想法，不急着给彼此下结论。", "双方都愿意在真实状态下继续认识；不适合也允许体面停止。")
        Phase.INTEREST -> Step("表达好感", "让对方知道你有进一步了解的意愿，而不是用暗示要求回报。",
            listOf("真实而有分寸的好感", "确认是否愿意进一步认识", "接受友情、拒绝或尚不确定的回应"),
            "我挺喜欢跟你相处的，想更认真地了解你。你怎么想？", "对方明确表示也愿意进一步了解，再商量共同活动。")
        Phase.DATE -> Step("邀约见面", "一次低压力、可拒绝的邀请，商量双方都舒服的安排。",
            listOf("具体活动和时间", "在公共、安全、双方愿意的场合见面", "时间不合适或不愿意时尊重安排"),
            "周末要不要一起喝杯咖啡？如果你有别的安排也没关系。", "双方明确同意见面并有持续了解意愿；见面不代表确认恋爱。")
        Phase.DEFINE -> Step("确认关系", "明确彼此想要怎样的关系，不从付出、见面或亲密行为推断承诺。",
            listOf("交流对关系和未来的期待", "询问双方是否愿意确定恋爱关系", "一起谈清相处、边界与节奏"),
            "我想认真和你发展恋爱关系，也想知道你是不是有同样的想法。", "只有双方明确同意，才确认恋爱关系；不确定就继续尊重沟通。")
        Phase.PARTNERSHIP -> Step("稳定关系", "用持续的真实沟通维护双方关系，不靠猜测或测试。",
            listOf("彼此需求和感受", "金钱、时间、隐私与亲密边界", "出现误会时及时修复"),
            "最近相处里，你觉得有什么挺好的，或者希望我们一起调整的？", "阶段不是竞争；按双方约定维护关系，随时尊重改变和拒绝。")
        Phase.REPAIR -> Step("关系修复", "在双方愿意的前提下处理误会、冲突、失望及边界问题。",
            listOf("描述具体事实和自己的感受", "确认对方需求和自己的责任", "协商可信的小调整与是否继续"),
            "我想把这件事好好说清楚，听听你的感受，也说说我的真实想法。", "双方愿意修复且尊重界限才继续；明确拒绝就停止。")
        Phase.PAUSE -> Step("需要冷静", "放慢或停止主动推进，尊重明确拒绝和双方边界。",
            listOf("承认对方表达的边界", "如需暂停，明确告知并给空间", "不以等待、花钱或连续发消息施压"),
            "明白了，我尊重你的感受和决定。", "只有对方自愿重新开启交流，双方都愿意时才重新讨论。")
    }

    fun evaluate(confirmedStage: String, chat: String): Guidance {
        val lines = chat.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList().takeLast(16)
        val other = lines.filter { it.startsWith("对方：") || it.startsWith("对方:") }.map { it.substring(3) }
        val latest = other.lastOrNull().orEmpty()
        val mine = lines.count { it.startsWith("我：") || it.startsWith("我:") }
        val boundary = other.any { message -> listOf("别联系", "不要联系", "别再发", "不想谈恋爱", "只想做朋友", "不想继续", "别这样", "不愿意继续").any { it in message } }
        val current = if (boundary) Phase.PAUSE else phase(confirmedStage)
        val step = step(current)
        val evidence = when {
            boundary -> "对方近日明确表达了拒绝、暂停或友情边界；不继续推进。"
            other.isEmpty() -> "目前没有可确认的对方发言，无法判断互动意愿。"
            listOf("愿意一起", "好啊一起", "可以见面", "愿意见面", "我也喜欢你", "我也想了解").any { it in latest } ->
                "对方最新句话存在明确回应线索；只确认其字面意义，关系是否变化仍由双方确认。"
            mine == 0 -> "仅看到对方消息，互相投入的证据不足。"
            else -> "近期双方都有可见交流，但消息数量不等于好感，也不能自动确认恋爱阶段。"
        }
        val recommendation = if (boundary || current == Phase.PAUSE) "尊重界限，不寻找绕过拒绝的方式。"
            else step.goal + " " + step.advanceWhen
        return Guidance(current, step, evidence, recommendation)
    }
}
