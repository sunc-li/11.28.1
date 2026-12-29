package com.suncli.groksocial.ai

/** Confirmed self-reports are separate from contact notes and model-generated inferences. */
data class PersonalMemory(
    val id: String,
    val category: String,
    val text: String,
    val updatedAt: Long,
    val usableInSuggestions: Boolean
)

object PersonalMemoryRecall {
    val categories = listOf("成长经历", "感情观", "价值观", "表达习惯", "兴趣与生活", "压力与沟通", "当下状态", "其他")

    fun inferCategory(text: String): String = when {
        listOf("刚睡醒", "刚醒", "今天心情", "此刻", "现在的状态", "工作状态").any { it in text } -> "当下状态"
        listOf("小时候", "童年", "父母", "家庭", "上学", "长大").any { it in text } -> "成长经历"
        listOf("紧张", "着急", "脑子", "压力", "争吵", "冷淡", "不知怎么").any { it in text } -> "压力与沟通"
        listOf("感情", "恋爱", "喜欢", "伴侣", "分手").any { it in text } -> "感情观"
        listOf("说话", "表达", "语气", "开玩笑", "聊天").any { it in text } -> "表达习惯"
        listOf("价值", "原则", "尊重", "诚实", "信任").any { it in text } -> "价值观"
        listOf("爱好", "兴趣", "工作", "生活", "吃", "运动").any { it in text } -> "兴趣与生活"
        else -> "其他"
    }

    private fun grams(text: String): Set<String> {
        val normalized = text.lowercase().filter { it.isLetterOrDigit() }
        return normalized.windowed(2).toSet()
    }

    /** Bounded, deterministic recall. No private-only entry is eligible. */
    fun forSuggestions(memories: List<PersonalMemory>, query: String, limit: Int): String {
        if (limit <= 0) return ""
        val queryGrams = grams(query.takeLast(1800))
        val category = inferCategory(query)
        val ranked = memories.filter { it.usableInSuggestions && it.text.isNotBlank() && it.category != "当下状态" }
            .map { memory ->
                val matches = grams(memory.text).intersect(queryGrams).size
                val stable = memory.category in listOf("价值观", "表达习惯", "压力与沟通")
                val rank = matches * 4 + (if (stable) 2 else 0) + (if (memory.category == category && category != "其他") 3 else 0)
                memory to rank
            }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<PersonalMemory, Int>> { it.second }.thenByDescending { it.first.updatedAt })
        return buildString {
            for ((memory, _) in ranked.take(6)) {
                val remaining = limit - length
                if (remaining < 20) break
                val line = "${memory.category}：${memory.text.replace(Regex("[\\r\\n]+"), " ")}"
                appendLine(line.take(remaining - 1))
            }
        }.trim()
    }

    fun nextQuestion(category: String): String = when (category) {
        "成长经历" -> "那段经历对现在的你有什么影响？"
        "感情观" -> "你希望一段感情里，对方最能理解你哪一点？"
        "价值观" -> "能说说哪件事让你形成这个想法吗？"
        "表达习惯" -> "平时遇到你很在乎的人，你想用什么语气表达？"
        "兴趣与生活" -> "这件事对你来说最有意思或最重要的地方是什么？"
        "压力与沟通" -> "当你着急却说不出口时，你其实最想让对方知道什么？"
        "当下状态" -> "这种感受只是在今天出现，还是在某些情境下经常发生？"
        else -> "这件事后来怎样影响了你的选择或跟人的相处？"
    }
}
