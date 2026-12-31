package com.suncli.groksocial.ai

// 小宝宝到此一游

/** A visible time label is contextual, never fabricated as a precise per-message timestamp. */
data class HistoryMessage(val sender: String, val text: String, val visibleTime: String = "",
                          val observedAt: Long = 0, val gapBefore: Boolean = false)
data class HistoryMerge(val messages: List<HistoryMessage>, val added: Int, val gap: Boolean)

object ChatHistoryCore {
    private val dateLabel = Regex("^(?:(?:\\d{4}年)?\\d{1,2}月\\d{1,2}日|\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|今天|昨天|前天|星期[一二三四五六日天]|周[一二三四五六日天])(?:\\s*(?:凌晨|早上|上午|中午|下午|晚上)?\\s*\\d{1,2}[:：]\\d{2})?$")
    private val timeLabel = Regex("^(?:凌晨|早上|上午|中午|下午|晚上)?\\s*\\d{1,2}[:：]\\d{2}$")
    fun isVisibleTimeLabel(text: String): Boolean =
        text.trim().let { it.length <= 30 && (dateLabel.matches(it) || timeLabel.matches(it)) }
    private fun same(a: HistoryMessage, b: HistoryMessage): Boolean =
        a.text == b.text && a.sender == b.sender &&
            (a.visibleTime.isBlank() || b.visibleTime.isBlank() || a.visibleTime == b.visibleTime)
    private fun informative(items: List<HistoryMessage>): Boolean =
        items.size >= 2 && items.any { it.text.length >= 4 || it.visibleTime.isNotBlank() } ||
            items.size == 1 && items[0].text.length >= 12 && items[0].visibleTime.isNotBlank()
    private fun enriched(old: HistoryMessage, new: HistoryMessage): HistoryMessage =
        if (old.visibleTime.isBlank() && new.visibleTime.isNotBlank()) old.copy(visibleTime = new.visibleTime) else old

    /** Capture is deliberately top-to-bottom. A missing overlap is preserved as a gap, not guessed. */
    fun merge(existing: List<HistoryMessage>, frame: List<HistoryMessage>, max: Int = 2000): HistoryMerge {
        if (frame.isEmpty() || max <= 0) return HistoryMerge(existing, 0, false)
        if (existing.isEmpty()) return HistoryMerge(frame.take(max), frame.size.coerceAtMost(max), false)
        if (frame.size <= existing.size && informative(frame)) {
            for (start in (existing.size - frame.size) downTo 0) {
                if (frame.indices.all { same(existing[start + it], frame[it]) }) {
                    val updated = existing.toMutableList()
                    frame.indices.forEach { i -> updated[start+i] = enriched(updated[start+i], frame[i]) }
                    return HistoryMerge(updated, 0, false)
                }
            }
        }
        var overlap = 0
        for (n in minOf(existing.size, frame.size) downTo 1) {
            val prefix = frame.take(n)
            if (informative(prefix) && prefix.indices.all { same(existing[existing.size-n+it], prefix[it]) }) {
                overlap = n
                break
            }
        }
        val merged = existing.toMutableList()
        if (overlap > 0) for (i in 0 until overlap) {
            val index = existing.size - overlap + i
            merged[index] = enriched(merged[index], frame[i])
        }
        val extra = frame.drop(overlap).take((max - existing.size).coerceAtLeast(0))
        val gap = overlap == 0 && extra.isNotEmpty()
        merged += extra.mapIndexed { i, message -> if (i == 0 && gap) message.copy(gapBefore = true) else message }
        return HistoryMerge(merged, extra.size, gap)
    }

    /** Enrich known rows using unique, same-direction, exact text matches in the recent window.
     * Do not append another channel's frame, guess identity or overwrite a different visible label. */
    fun enrichVisibleTimes(existing: List<HistoryMessage>, supplement: List<HistoryMessage>): List<HistoryMessage> {
        if (existing.isEmpty()) return existing
        val updated = existing.toMutableList()
        val from = (updated.size - 80).coerceAtLeast(0)
        supplement.filter { it.visibleTime.isNotBlank() && it.sender != "未知" }.forEach { observed ->
            val matches = (from until updated.size).filter { i ->
                updated[i].sender == observed.sender && updated[i].text == observed.text
            }
            if (matches.size == 1) {
                val i = matches.first()
                if (updated[i].visibleTime.isBlank()) updated[i] = updated[i].copy(visibleTime = observed.visibleTime)
            }
        }
        return updated
    }

    data class Review(val evidence: String, val phaseCandidate: String, val next: String)
    fun review(history: List<HistoryMessage>): Review {
        val recent = history.takeLast(160)
        val known = recent.filter { it.sender == "对方" || it.sender == "我" }
        val left = known.filter { it.sender == "对方" }
        val right = known.filter { it.sender == "我" }
        val otherQuestions = left.count { it.text.contains("？") || it.text.contains("?") }
        val myQuestions = right.count { it.text.contains("？") || it.text.contains("?") }
        val evidence = "最近可见片段：对方 ${left.size} 条（问号 ${otherQuestions} 条），我 ${right.size} 条（问号 ${myQuestions} 条），未知归属 ${recent.size-known.size} 条；" +
            "归档中的顺序与时间标签仅来自屏幕，可能缺段。数量与回复频率不是好感。"
        val latestOther = left.takeLast(8).map { it.text }
        val stop = latestOther.any { text -> listOf("只想做朋友", "不想谈恋爱", "别联系", "不要联系", "不想继续").any { it in text } }
        if (stop) return Review(evidence, "冷静/暂停（待核对最新上下文）", "尊重已经表达的边界，不通过技巧继续施压。")
        if (known.size < 4 || left.isEmpty() || right.isEmpty()) return Review(evidence, "信息不足", "先把真实可见聊天整理完整，不猜测阶段。")
        val invite = left.any { listOf("可以见面", "我愿意见面", "一起去", "一起喝咖啡").any { phrase -> phrase in it.text } }
        val myInvite = right.any { listOf("要不要见面", "一起去", "一起喝咖啡", "想见你").any { phrase -> phrase in it.text } }
        val myInterest = right.any { listOf("喜欢跟你相处", "想认真了解你", "我喜欢你").any { phrase -> phrase in it.text } }
        val theirInterest = left.any { listOf("我也喜欢你", "我也想了解你", "我也喜欢跟你相处").any { phrase -> phrase in it.text } }
        val casual = known.count { msg -> listOf("早安","晚安","吃饭","吃了","在干嘛","下班","睡觉","哈哈","嗯").any { it in msg.text } }
        return when {
            invite && myInvite -> Review(evidence, "邀约见面线索（不是已确认关系）", "确认双方时间、活动和意愿，不以见面推断承诺。")
            myInterest && theirInterest -> Review(evidence, "双向表达好感线索（待双方明确确认）", "交流真实关系期待，询问是否愿意进一步了解。")
            casual * 2 >= known.size -> Review(evidence, "普通闲聊或熟悉期线索", "对方愿意聊时，可从一个共同兴趣或实际生活细节展开；不强行推进。")
            otherQuestions == 0 && myQuestions >= 3 -> Review(evidence, "互动信息不充分", "观察对方是否也愿意分享或提问；不靠单向投入证明价值。")
            else -> Review(evidence, "有双向交流，关系阶段尚待确认", "选择本阶段一个未聊清的问题，自然询问对方意愿。")
        }
    }
}
