package com.suncli.groksocial.ai

import android.content.Context

/** Offline-first fallback; never pretends to be a language model. */
object LocalAiEngine {
    fun isModelReady(context: Context): Boolean = true

    suspend fun ensureModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        onProgress(1L, 1L)
    }

    suspend fun analyze(context: Context, chatContext: String): String {
        val lines = chatContext.lines().map { it.trim() }.filter { it.isNotBlank() }.takeLast(50)
        require(lines.isNotEmpty()) { "没有识别到可分析的聊天文字" }
        fun messageOf(line: String, label: String) =
            line.removePrefix("$label：").removePrefix("$label:").trim()

        val opponentLines = lines.filter { it.startsWith("对方：") || it.startsWith("对方:") }
            .map { messageOf(it, "对方") }.filter { it.isNotBlank() }
        val ownLines = lines.filter { it.startsWith("我：") || it.startsWith("我:") }
        val unknownLines = lines.filter { it.startsWith("未知：") || it.startsWith("未知:") }
        val relationship = RelationshipProfile.load(context)

        if (opponentLines.isEmpty()) {
            val uncertainLatest = unknownLines.lastOrNull()
                ?.removePrefix("未知：")?.removePrefix("未知:")?.trim().orEmpty()
            return buildString {
                appendLine("【黄毛军师 · 归属待确认】")
                if (uncertainLatest.isNotBlank()) {
                    appendLine("局势判断：识别到了聊天文字，但暂时无法确认最后一句是不是对方发的，所以不对对方态度下定论。")
                    appendLine("节奏建议：先核对这句消息的发送者；如果确实是对方发的，可以用轻松、不冒进的方式接住。")
                    appendLine("首选回复：这句我有点好奇，你当时是怎么想的？")
                    appendLine("轻松备选：等一下，你这句话好像还有后半段，展开讲讲。")
                    appendLine("直接备选：我想听听你的真实想法，不用跟我客气。")
                    appendLine("一句话拆解：先给你可参考的接法，但必须先确认消息归属，避免把你自己发的话当成对方发言。")
                    appendLine("待确认原文：${uncertainLatest.take(180)}")
                } else {
                    appendLine("当前没有可靠识别到明确标记为「对方」的发言。")
                    appendLine("我不会把你自己发的话误当成对方态度，也不会凭空编一条回复。")
                    appendLine("建议：请核对消息归属，或手动提供对方最后一句原话。")
                }
                if (unknownLines.isNotEmpty()) appendLine("有 ${unknownLines.size} 条消息的发送者仍未确认。")
                if (ownLines.isNotEmpty()) appendLine("已识别到你自己的发言 ${ownLines.size} 条，这些不会用于推断对方态度。")
                appendLine("当前为离线规则版。开启 DeepSeek 后，仍须满足输入框聚焦、键盘可见等条件才会请求云端。")
            }
        }

        val latest = opponentLines.last()
        val allOpponent = opponentLines.joinToString(" ")
        val boundary = listOf("别联系", "不要联系", "不想聊", "不舒服", "拒绝", "停止", "别这样", "不喜欢这样")
            .any { it in allOpponent }
        val tense = listOf("生气", "烦", "别烦我", "算了", "无语", "不想说", "随便").any { it in latest }
        val playful = listOf("哈哈", "😂", "🤣", "笑死", "有意思", "逗你", "开玩笑").any { it in latest }
        val positive = listOf("想你", "喜欢你", "想见你", "一起去", "亲爱的", "宝贝", "😘", "❤️", "😍").any { it in latest }
        val question = listOf("？", "?", "吗", "怎么", "为什么", "哪儿", "哪里", "什么").any { it in latest }

        val assessment = when {
            boundary -> "对方出现了边界或不适表达。不要把它当成欲擒故纵，也不要继续试探。"
            tense -> "最近一句带有烦躁或降温信号。先收住，不急着解释、争辩或索取回应。"
            playful -> "最近一句有轻松、玩笑的成分，可以顺着气氛接梗，但别突然把暧昧强度拉满。"
            positive -> "最近一句出现亲近表达，可以自然接住好意；单凭这一句还不能判断关系承诺。"
            question -> "对方在向你抛问题。先正面回答，再补一点自己的细节，别只用反问把球踢回去。"
            else -> "目前更适合沿着对方刚说的具体内容往下聊，不需要刻意表演高情商。"
        }
        val best = when {
            boundary -> "明白，我尊重你的意思，先不打扰了。"
            tense -> "好，我先不跟你争这个。等你想聊的时候再说。"
            playful -> "你这话说得，我都不知道该先反驳还是先笑了。"
            positive -> "你这么说我还挺开心的，跟你聊天确实挺轻松。"
            question -> "这个我认真回答你。不过我也有点好奇，你怎么突然想到问这个？"
            else -> "你这句我有点好奇，展开讲讲？我想听听你后面怎么说。"
        }
        val playfulAlt = when {
            boundary || tense -> "这时候不建议再加俏皮话，先给对方空间。"
            playful -> "你先别笑得这么得意，我可还没认输呢。"
            positive -> "你这句有点犯规啊，我都不知道该怎么接了。"
            else -> "你先把故事讲完整，我感觉后面应该还有料。"
        }
        val directAlt = when {
            boundary || tense -> "我尊重你的感受，先停在这里。"
            positive -> "我也愿意多了解你，咱们按舒服的节奏来。"
            else -> "我挺愿意继续了解你的，咱们自然点聊。"
        }
        val stageHint = when {
            boundary || tense -> "暂停推进，尊重边界，不连续追问。"
            relationship.warmthScore < 25 -> "初步了解阶段：轻松交流，少用过度亲密的称呼。"
            relationship.warmthScore < 50 -> "已有一些互动：观察双方是否都会主动分享和提问。"
            relationship.warmthScore < 75 -> "可以小幅增加个人分享，或提出低压力的共同活动。"
            else -> "可以更明确表达兴趣或提出具体邀约，但仍给对方选择空间。"
        }

        return buildString {
            appendLine("【黄毛军师 · 本机轻量版】")
            appendLine("局势判断：$assessment")
            appendLine("节奏建议：" + when {
                boundary -> "暂停联系，先尊重对方边界。"
                tense -> "放松一点，停止追问和解释。"
                playful || positive -> "顺势聊，可以轻轻推进，不要用力过猛。"
                else -> "顺着话题聊，先把内容接住。"
            })
            appendLine("首选回复：$best")
            appendLine("轻松备选：$playfulAlt")
            appendLine("直接备选：$directAlt")
            appendLine()
            appendLine("一句话拆解：" + if (boundary || tense) "这轮重点不是挽回气氛，而是让对方感到边界被尊重。" else "有吸引力不等于耍套路，关键是接住对方的话，再自然表达自己的态度。")
            appendLine()
            appendLine("当前人设：${relationship.personaName}；表达风格：${relationship.personaStyle}")
            appendLine("沟通目标：${relationship.personaGoal}")
            appendLine("联系人：${relationship.contactName.ifBlank { "未命名联系人" }}；关系阶段：${relationship.relationStage}")
            appendLine("亲近度参考：${relationship.warmthScore}/100（仅为你手动设定的主观参考，不是对方好感概率）")
            appendLine("关系节奏提示：$stageHint")
            appendLine("关系档案摘要：")
            appendLine(RelationshipJournal.summary(context, relationship.contactName))
            if (relationship.contactNotes.isNotBlank()) appendLine("联系人备注：${relationship.contactNotes.take(220)}")
            appendLine()
            appendLine("识别说明：本次只使用明确标记为「对方」的消息；${unknownLines.size} 条未知归属消息未用于判断。")
            appendLine("能力说明：这是离线规则版，无法像大模型一样真正理解复杂上下文。若要更贴合语境的临场表达，请主动开启 DeepSeek；云端请求仍受输入框聚焦和键盘可见的限制。")
        }
    }

    fun suggestIdle(context: Context, chatContext: String): String {
        val lines = chatContext.lines().map { it.trim() }.filter { it.isNotBlank() }
        val latestOtherLine = lines.lastOrNull { it.startsWith("对方：") || it.startsWith("对方:") }
        val latestOther = latestOtherLine?.let {
            it.substringAfter(if (it.startsWith("对方：")) "：" else ":").trim()
        }?.takeIf { it.isNotBlank() }
        if (latestOther.isNullOrBlank()) {
            return "分析：没有可靠识别到对方最近发言，先不要凭空编造话题。\n建议：不必为了维持聊天而硬找话题，等有真实内容再自然开启。"
        }
        val topic = latestOther.replace(Regex("\\s+"), " ").take(28).trimEnd('，', '。', '？', '?')
        val boundary = listOf("别联系", "不想聊", "不要", "不舒服", "拒绝", "停止").any { it in latestOther }
        if (boundary) return "分析：对方最近表达了边界或不适。\n建议：先停止主动联系，给对方空间。"
        return "分析：对方刚才提到「$topic」。如果确实还有自然的后续，再顺着这个细节聊；不必为了刷存在感而发消息。\n建议：等一个真实、具体的分享点，比硬凑开场更自然。"
    }

    fun close() = Unit
}
