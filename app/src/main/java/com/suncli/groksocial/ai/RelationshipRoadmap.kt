package com.suncli.groksocial.ai

/**
 * 2.0 Redesign – Romantic progression roadmap.
 * Early phases default to building attraction and preventing friend-zone.
 * Sexual/intimacy topics are first-class once trust exists.
 * Only clear rejection forces PAUSE.
 */
object RelationshipRoadmap {
    enum class Phase {
        INTRODUCTION, GETTING_TO_KNOW, COMPATIBILITY,
        INTEREST, DATE, DEFINE, PARTNERSHIP, REPAIR, PAUSE
    }

    data class Step(
        val label: String,
        val goal: String,
        val discuss: List<String>,
        val sample: String,
        val advanceWhen: String
    )

    data class Guidance(
        val phase: Phase,
        val step: Step,
        val evidence: String,
        val recommendation: String
    )

    val labels = listOf(
        "初识·带态度", "熟悉·建吸引", "适配·筛意图",
        "暧昧·加张力", "邀约·见面", "确认关系",
        "稳定·深化亲密", "关系修复", "暂停/退出"
    )

    fun phase(stage: String): Phase = when (stage) {
        "熟悉中", "稳定互动", "熟悉·建吸引" -> Phase.GETTING_TO_KNOW
        "相互了解与适配", "适配·筛意图" -> Phase.COMPATIBILITY
        "表达好感", "暧昧观察", "暧昧·加张力" -> Phase.INTEREST
        "邀约见面", "邀约·见面" -> Phase.DATE
        "确认关系" -> Phase.DEFINE
        "稳定关系", "亲密关系", "稳定·深化亲密" -> Phase.PARTNERSHIP
        "关系修复" -> Phase.REPAIR
        "需要冷静", "暂停/退出" -> Phase.PAUSE
        else -> Phase.INTRODUCTION
    }

    fun step(phase: Phase): Step = when (phase) {
        Phase.INTRODUCTION -> Step(
            "初识·带态度",
            "用真实细节+态度开场，尽早埋下浪漫可能性，而不是纯礼貌认识。",
            listOf("有锋芒的自我介绍", "共同兴趣+个人品味", "轻度调侃试探对方是否接得住"),
            "刚看到你发的，挺有意思。你平时就这样直接？",
            "对方愿意接话或反击调侃，再进入更深了解。"
        )
        Phase.GETTING_TO_KNOW -> Step(
            "熟悉·建吸引",
            "聊生活与价值观的同时建立吸引力，并主动防止滑向普通朋友。",
            listOf("真实生活+个人标准", "对感觉与吸引力的看法", "适时制造一点拉扯与期待"),
            "跟你聊这些还挺自在。我不太想一直停在表面，你呢？",
            "双方持续投入且没有明确“只做朋友”信号时，开始表达更明确的好感。"
        )
        Phase.COMPATIBILITY -> Step(
            "适配·筛意图",
            "确认双方是不是都往恋爱方向看，并筛选现实与感觉是否合拍。",
            listOf("交往意图是否一致", "生活节奏与标准", "化学反应/感觉本身"),
            "我是奔着认真认识来的。你现在更想找什么？",
            "意图一致且感觉对味，再明确表达好感并考虑见面。"
        )
        Phase.INTEREST -> Step(
            "暧昧·加张力",
            "把好感说清楚，用调侃、节奏、态度持续制造暧昧张力。",
            listOf("直接表达好感", "暧昧调侃与拉扯", "确认对方是否也愿意靠近"),
            "我挺喜欢跟你相处的感觉，想再靠近一点。你怎么想？",
            "对方明确正向回应后，推进到具体邀约；被划为朋友则停止浪漫推进。"
        )
        Phase.DATE -> Step(
            "邀约·见面",
            "带意图的邀请，见面后用具体感受继续升温。",
            listOf("具体时间与活动", "见面后的真实感受+轻微暧昧", "拒绝时干净停止"),
            "这周见一面。我想知道现实中的你是不是也这么有意思。",
            "双方愿意见面并继续了解；见面本身不自动等于确认恋爱。"
        )
        Phase.DEFINE -> Step(
            "确认关系",
            "明确是否确定恋爱关系，并自然打开身体亲密与性话题入口。",
            listOf("是否确定关系", "排他与信任", "身体亲密舒适度", "性偏好交流的意愿"),
            "我想认真跟你在一起。你呢？另外，关于更近的亲密，你愿意慢慢聊吗？",
            "双方明确同意才确认关系；性与身体话题必须双方自愿。"
        )
        Phase.PARTNERSHIP -> Step(
            "稳定·深化亲密",
            "在稳定关系中保持情绪连接、欲望表达，并深入性偏好、幻想、主导/服从等话题。",
            listOf("日常情绪价值", "持续表达吸引与欲望", "性偏好/尺度/SM/取向的坦诚交流", "未来真实规划"),
            "有时候我会突然很想你。关于床上喜欢的方式，你有没有想让我更懂你的？",
            "按双方约定维护关系；任何性探索都必须可随时停止。"
        )
        Phase.REPAIR -> Step(
            "关系修复",
            "在双方愿意的前提下处理冲突与失望，先听清楚再谈责任。",
            listOf("具体事实与感受", "自己的责任", "是否还想继续"),
            "我想先听懂你为什么不舒服，再说我的部分。",
            "双方自愿修复才继续；明确拒绝就进入暂停。"
        )
        Phase.PAUSE -> Step(
            "暂停/退出",
            "对方明确拒绝、只要朋友或要求空间时，立刻停止所有浪漫与性推进。",
            listOf("承认对方边界", "干净停止", "不纠缠、不贬低、不反复试探"),
            "明白，我尊重你的意思，到此为止。",
            "只有对方自愿重新开启，才重新讨论。"
        )
    }

    fun evaluate(confirmedStage: String, chat: String): Guidance {
        val lines = chat.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList().takeLast(16)
        val other = lines.filter { it.startsWith("对方：") || it.startsWith("对方:") }
            .map { it.substring(3) }
        val latest = other.lastOrNull().orEmpty()
        val mine = lines.count { it.startsWith("我：") || it.startsWith("我:") }

        val boundary = other.any { msg ->
            listOf(
                "别联系", "不要联系", "别再发", "不想谈恋爱", "只想做朋友",
                "不想继续", "别这样", "不愿意继续", "没感觉", "不喜欢你"
            ).any { it in msg }
        }

        val current = if (boundary) Phase.PAUSE else phase(confirmedStage)
        val step = step(current)

        val evidence = when {
            boundary -> "对方已明确表达拒绝、只要朋友或要求停止；立即停止浪漫推进。"
            other.isEmpty() -> "目前没有可确认的对方发言，无法判断互动意愿。"
            listOf("愿意一起", "好啊一起", "可以见面", "愿意见面", "我也喜欢你",
                "我也想了解", "想见你", "喜欢你").any { it in latest } ->
                "对方最新表达存在明确正向线索；仍需双方确认关系变化。"
            listOf("只想做朋友", "当朋友", "朋友就好").any { it in latest } ->
                "出现朋友区信号，需要立刻确认意图，否则容易彻底朋友化。"
            mine == 0 -> "仅看到对方消息，互相投入证据不足。"
            else -> "双方有可见交流。注意保持张力，避免变成无目的的高频闲聊。"
        }

        val recommendation = if (boundary || current == Phase.PAUSE) {
            "尊重明确拒绝，停止所有推进。不寻找绕过拒绝的方式。"
        } else {
            step.goal + " " + step.advanceWhen
        }

        return Guidance(current, step, evidence, recommendation)
    }
}
