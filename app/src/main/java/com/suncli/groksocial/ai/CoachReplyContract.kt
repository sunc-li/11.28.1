package com.suncli.groksocial.ai

/** One presentation contract for local rules, on-device generation and opt-in cloud replies. */
object CoachReplyContract {
    private val labels = listOf("局势判断", "节奏建议", "首选回复", "轻松备选", "直接备选", "一句话拆解")
    private val labelPattern = Regex("^(?:【(\\S+?)】|(" + labels.joinToString("|") + ")[：:])\\s*(.*)$")

    fun normalize(raw: String): String {
        val clean = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
        val sections = clean.replace("**","").replace(
            Regex("[；;\\s]+(?=(?:局势判断|节奏建议|首选回复|轻松备选|直接备选|一句话拆解)[：:])"), "\n")
        val lines = mutableListOf<String>()
        var pending: String? = null
        for (original in sections.lineSequence()) {
            val line = original.trim().removePrefix("- ").removePrefix("* ").replace("**", "").trim()
            if (line.isBlank()) continue
            val match = labelPattern.matchEntire(line)
            if (match != null) {
                val key = match.groupValues[1].ifBlank { match.groupValues[2] }
                val value = match.groupValues[3].trim().removePrefix("：").removePrefix(":").trim()
                pending = null
                if (key in labels) {
                    if (value.isBlank()) pending = key else lines.add("$key：$value")
                } else lines.add(line)
            } else {
                if (pending != null) {
                    lines.add("$pending：$line")
                    pending = null
                } else lines.add(line)
            }
        }
        return lines.joinToString("\n")
    }

    fun replyOptions(raw: String): List<String> {
        val accepted = setOf("首选回复", "轻松备选", "直接备选")
        return normalize(raw).lineSequence().mapNotNull { line ->
            val key = line.substringBefore("：")
            if (key !in accepted) null
            else line.substringAfter("：", "").trim()
                .takeIf { it.isNotBlank() && !it.startsWith("建议暂不回复") &&
                    !it.startsWith("暂不回复") && !it.startsWith("先直接回答") && !it.startsWith("这条短回复") && it.none { ch -> ch == '[' || ch == '【' } }
        }.distinct().take(3).toList()
    }

    fun recentChat(raw: String, limit: Int): String {
        val messages = raw.lineSequence().filter {
            it.startsWith("对方：") || it.startsWith("我：") || it.startsWith("未知：") ||
                it.startsWith("对方:") || it.startsWith("我:") || it.startsWith("未知:")
        }.toList()
        val result = mutableListOf<String>()
        var used = 0
        for (line in messages.asReversed()) {
            val shortened = if (line.length <= limit) line else {
                val prefix = line.take(3)
                prefix + line.takeLast((limit - prefix.length).coerceAtLeast(0))
            }
            if (result.isNotEmpty() && used + shortened.length + 1 > limit) break
            result.add(shortened)
            used += shortened.length + 1
        }
        return result.asReversed().joinToString("\n")
    }

    /** Keep specific factual choices distinct from fabricated personal details. */
    fun mealChoices(text: String): List<String> {
        if (!listOf("吃", "晚饭", "午饭", "晚餐", "午餐").any { text.contains(it) }) return emptyList()
        val options = listOf("火锅", "烧烤", "川菜", "粤菜", "面条", "米饭", "烤肉", "饺子", "汉堡", "寿司", "麻辣烫", "外卖")
        return options.filter { text.contains(it) }.sortedBy { text.indexOf(it) }
    }
}
