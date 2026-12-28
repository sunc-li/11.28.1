package com.suncli.groksocial.ai

import android.content.Context

/**
 * Offline-first analyzer. First launch requires no model download, account, API key or network.
 * A remote DeepSeek provider can be added as an explicit opt-in enhancement in a later setting.
 */
object LocalAiEngine {
    fun isModelReady(context: Context): Boolean = true

    suspend fun ensureModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        onProgress(1L, 1L)
    }

    suspend fun analyze(context: Context, chatContext: String): String {
        val lines = chatContext.lines().map { it.trim() }.filter { it.isNotBlank() }.takeLast(30)
        require(lines.isNotEmpty()) { "没有识别到可分析的聊天文字" }
        val joined = lines.joinToString(" ")
        val lower = joined.lowercase()

        val tone = when {
            listOf("想你", "喜欢你", "爱你", "亲亲", "抱抱", "暧昧", "宝贝", "😘", "❤️", "😍").any { it in joined } ->
                "语气观察：出现了亲近或暧昧表达，可能是在拉近距离；仅凭文字不能确定对方真实意图。"
            listOf("生气", "烦", "别烦我", "算了", "无语", "不想聊").any { it in joined } ->
                "语气观察：文字中可能带有烦躁或疏离情绪，建议先降低交流压力。"
            listOf("哈哈", "😂", "🤣", "笑死", "有趣").any { it in joined } ->
                "语气观察：对话中有轻松、玩笑的信号。"
            listOf("？", "吗", "怎么", "为什么", "哪儿", "哪里").any { it in joined } ->
                "语气观察：对方可能在寻求信息或进一步了解，可以针对问题回应。"
            else -> "语气观察：目前信息有限，暂未发现明确的情绪或关系信号。"
        }

        val reply = when {
            listOf("不想", "不要", "别联系", "拒绝", "不舒服", "停止").any { it in joined } ->
                "回复参考： “好，我尊重你的想法，不勉强。你愿意聊的时候再说。”"
            listOf("想你", "喜欢你", "爱你", "亲亲", "抱抱", "宝贝").any { it in joined } ->
                "回复参考： “你这么说让我有点心动。你现在最想和我分享什么？”"
            listOf("在吗", "干嘛呢", "忙吗", "有空吗").any { it in joined } ->
                "回复参考： “在呀，刚好有空。你怎么啦？”"
            listOf("谢谢", "感谢").any { it in joined } ->
                "回复参考： “不客气，能帮到你就好。”"
            else -> "回复参考： “我想听听你的想法，你可以再多说一点。”"
        }

        return "$tone\n对话趋势：这是基于当前可见文字的初步判断，建议结合前后文，不要把推测当成事实。\n$reply\n\n当前使用离线基础分析，不会把聊天内容发送到云端。"
    }

    fun close() = Unit
}
