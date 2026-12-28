package com.suncli.groksocial.ai

import android.content.Context

/**
 * Offline-first heuristic coach. This is deliberately labelled as rules, not an LLM.
 * It produces several response styles and separates observable cues from uncertain inference.
 */
object LocalAiEngine {
    fun isModelReady(context: Context): Boolean = true

    suspend fun ensureModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        onProgress(1L, 1L)
    }

    suspend fun analyze(context: Context, chatContext: String): String {
        val lines = chatContext.lines().map { it.trim() }
            .filter { it.isNotBlank() }.takeLast(40)
        require(lines.isNotEmpty()) { "没有识别到可分析的聊天文字" }
        val joined = lines.joinToString(" ")
        val lower = joined.lowercase()

        val boundary = listOf("不想", "不要", "别联系", "拒绝", "不舒服", "停止", "别这样")
            .any { it in joined }
        val positive = listOf("想你", "喜欢你", "爱你", "亲亲", "抱抱", "暧昧", "宝贝", "😘", "❤️", "😍")
            .any { it in joined }
        val tense = listOf("生气", "烦", "别烦我", "算了", "无语", "不想聊", "随便")
            .any { it in joined }
        val playful = listOf("哈哈", "😂", "🤣", "笑死", "有趣", "哈哈哈").any { it in joined }
        val question = listOf("？", "吗", "怎么", "为什么", "哪儿", "哪里").any { it in joined }

        val signals = buildList {
            if (positive) add("亲近信号：出现喜欢、想念或亲昵称呼等表达。")
            if (tense) add("压力信号：出现烦躁、疏离或结束话题的表达。")
            if (playful) add("轻松信号：出现笑声或玩笑表达。")
            if (question) add("互动信号：出现疑问或进一步了解的提问。")
            if (!positive && !tense && !playful && !question) add("可观察信号有限：目前没有足够明显的情绪线索。")
        }

        val assessment = when {
            boundary -> "优先尊重边界。对方可能在表达拒绝或不适，不要追问、施压或连续发送消息。"
            tense -> "建议先降低交流强度，回应对方表达的感受，不急于争辩或要求解释。"
            positive -> "对话出现亲近表达，可以自然回应，但不要仅凭几个词就认定关系或承诺。"
            question -> "对方似乎在寻求信息或了解，可以直接回答问题，再留一个轻松的交流入口。"
            else -> "上下文不足，先用开放式问题澄清，不急着推断对方的真实想法。"
        }

        val natural = when {
            boundary -> "好，我尊重你的感受，不勉强。你想聊的时候再说。"
            tense -> "我听到了，先不急着争论。你希望我怎么做会更舒服？"
            positive -> "听你这么说我挺开心的。你今天过得怎么样？"
            question -> "我可以跟你说说。你更想先了解哪一部分？"
            else -> "我想更准确地理解你，你愿意多说一点吗？"
        }
        val warm = when {
            boundary -> "收到，我会给你空间，也尊重你的决定。"
            tense -> "感觉这件事让你不太舒服，我愿意先听你说。"
            positive -> "你这样说让我心情很好，也想多了解你一点。"
            else -> "我在认真听，你的想法对我挺重要的。"
        }
        val light = when {
            boundary -> "明白，那我先不打扰啦。"
            tense -> "先暂停一下，咱们缓一缓再聊。"
            positive -> "这句话有点甜，我先记下了。"
            else -> "哈哈，那你接着说，我听着呢。"
        }

        val relationship = RelationshipProfile.load(context)
        val relationshipStageHint = when {
            boundary || tense -> "先稳住边界与舒适感，暂停关系推进，不要连续追问。"
            relationship.warmthScore < 25 -> "处于初步了解阶段：从对方明确表达的兴趣切入，轻量交流，不急于表白或索取承诺。"
            relationship.warmthScore < 50 -> "已有一定互动基础：围绕共同话题延展，观察对方是否也主动提问和发起交流。"
            relationship.warmthScore < 75 -> "可尝试小幅增加个人分享或提出低压力的共同活动邀请，给对方容易拒绝的空间。"
            else -> "互动亲近度主观评估较高：可提出具体但轻松的下一步邀约，仍需确认对方意愿。"
        }

        return buildString {
            appendLine("【军师分析 · 本机规则版】")
            appendLine("可观察到的信号：")
            signals.forEach { appendLine("• $it") }
            appendLine()
            appendLine("【当前建议】")
            appendLine(assessment)
            appendLine()
            appendLine("【回复候选】")
            val tailoredNatural = when {
                relationship.personaName.contains("幽默") -> if (boundary) natural else "我认真听着呢，不过先让我确认一下：你最在意的是哪一点？"
                relationship.personaName.contains("成熟") -> if (boundary) natural else "我理解你的意思，我们可以把重点说清楚，再看怎么处理。"
                relationship.personaName.contains("温柔") -> if (boundary) natural else "谢谢你愿意告诉我这些，我想先理解你的感受。"
                relationship.personaName.contains("自信") -> if (boundary) natural else "我愿意继续了解你，也尊重彼此舒服的节奏。"
                else -> natural
            }
            appendLine("自然：$tailoredNatural")
            appendLine("温和：$warm")
            appendLine("轻松：$light")
            appendLine()
            appendLine("【人设与关系推进】")
            appendLine("当前人设：${relationship.personaName}；风格：${relationship.personaStyle}")
            appendLine("沟通目标：${relationship.personaGoal}")
            appendLine("联系人：${relationship.contactName.ifBlank { "未命名联系人" }}；阶段：${relationship.relationStage}")
            appendLine("亲近度参考：${relationship.warmthScore}/100（你手动设定的主观参考，不是对方好感概率）")
            appendLine("建议：$relationshipStageHint")
            appendLine("【你主动汇报的长期关系档案】")
            appendLine(RelationshipJournal.summary(context, relationship.contactName))
            val recentEvidence = context.getSharedPreferences("relationship_profile", Context.MODE_PRIVATE)
                .getString("contact_" + relationship.contactName.trim().lowercase().hashCode().toString() + "_evidence_latest", "").orEmpty()
            if (recentEvidence.isNotBlank()) appendLine("近期互动线索：$recentEvidence")
            if (relationship.contactNotes.isNotBlank()) appendLine("联系人资料备注：${relationship.contactNotes.take(220)}")
            appendLine()
            appendLine("【判断边界】")
            appendLine("以上只根据当前可读取文字作启发式提示，不代表对方真实心理；请结合完整上下文自行判断。")
            appendLine("当前为离线规则分析，不是 DeepSeek 或其他大模型；内容仅在本机处理。")
        }
    }


    fun suggestIdle(context: Context, chatContext: String): String {
        val lines = chatContext.lines().map { it.trim() }.filter { it.isNotBlank() }
        val latestOtherLine = lines.lastOrNull { it.startsWith("对方：") || it.startsWith("对方:") }
        val latestOther = latestOtherLine?.let {
            it.substringAfter(if (it.startsWith("对方：")) "：" else ":").trim()
        }?.takeIf { it.isNotBlank() }
        if (latestOther.isNullOrBlank()) {
            return "分析：当前没有可靠识别到对方最近发言，先不要凭空编造话题。\n" +
                "自然：刚才聊到这里，我突然想到还有个小问题想问你，你最近有什么新鲜事吗？\n" +
                "轻松：我刚想到一个问题，不过不急，你有空再告诉我也行。\n" +
                "关心：你先忙自己的，等你方便了我们再接着聊。"
        }
        val topic = latestOther.replace(Regex("\\s+"), " ").take(28).trimEnd('，', '。', '？', '?')
        val boundary = listOf("别联系", "不想聊", "不要", "不舒服", "拒绝", "停止").any { it in latestOther }
        if (boundary) {
            return "分析：对方最近表达了边界或不适，不建议在沉默后主动追发。\n" +
                "自然：我尊重你的想法，先不打扰你了。\n" +
                "轻松：好，那我先给你一点空间。\n" +
                "关心：你不用急着回复，照顾好自己。"
        }
        return "分析：对方最近提到“$topic”，可以沿着这个具体内容自然延续，不必重新破冰。\n" +
            "自然：刚才你提到“$topic”，我还挺想听听后面呢，你后来怎么样了？\n" +
            "轻松：我突然又想到刚才那个“$topic”，感觉还有后续故事，哈哈。\n" +
            "关心：刚才你说的“$topic”，后来还顺利吗？"
    }

    fun close() = Unit
}
