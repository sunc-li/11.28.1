package com.suncli.groksocial.ai

data class MediaEvidence(val type: String, val visibleText: String, val labels: List<String>, val detail: String = "") {
    fun promptData(): String = buildString {
        appendLine("来源：用户选择的本机$type；仅提供核实得出的文字和可能的粗粒度类别。")
        if (visibleText.isNotBlank()) appendLine("可确认/待校对文字：${visibleText.take(1000)}")
        if (labels.isNotEmpty()) appendLine("图像候选类别（不代表真实含义或情绪）：${labels.take(10).joinToString("、")}")
        if (detail.isNotBlank()) appendLine(detail.take(300))
    }
    fun fallback(): String = when {
        visibleText.isNotBlank() -> "先确认文字内容是否准确；如果对方愿意聊，可以接住其中一个具体细节，再问一个自然的问题。\n参考表达：你刚才分享的内容我看到了，想听听你最想表达的是哪部分？"
        labels.isNotEmpty() -> "目前只识别到可能的图像类别，无法确认表情包梗、人物身份或真实感情。\n参考表达：这张图还挺有意思的，你发它是想到什么了吗？"
        else -> "目前没有足够可靠的图像文字或类别。请补充你知道的内容，避免猜测。"
    }
}
