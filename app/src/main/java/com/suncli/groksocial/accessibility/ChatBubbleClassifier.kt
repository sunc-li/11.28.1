package com.suncli.groksocial.accessibility

import kotlin.math.max
import kotlin.math.min

/** Conservative structural gate for text nodes harvested from chat windows. */
object ChatBubbleClassifier {
    data class Candidate(
        val text: String,
        val top: Int,
        val bottom: Int,
        val left: Int,
        val right: Int,
        val screenWidth: Int,
        val screenHeight: Int,
        val className: String,
        val clickable: Boolean,
        val editable: Boolean,
        val contentDescriptionOnly: Boolean,
        val semanticPath: String,
        val chatBottom: Int? = null
    )

    data class Decision(val accepted: Boolean, val reason: String)

    private val chrome = setOf(
        "+", "＋", "发送", "语音", "按住说话", "更多", "表情", "图片", "相册",
        "拍摄", "返回", "搜索", "设置", "聊天信息", "消息", "通讯录",
        "发现", "我", "正在输入", "输入消息", "输入内容", "添加", "更多功能"
    )
    private val messageHints = listOf(
        "message", "bubble", "chat_item", "msg_content", "message_content",
        "聊天消息", "消息气泡", "消息内容", "发送消息", "接收消息"
    )

    fun classify(c: Candidate): Decision {
        val text = c.text.trim()
        if (text.isEmpty()) return Decision(false, "empty")
        if (text in chrome) return Decision(false, "ui-label")
        if (text.matches(Regex("^\\d{1,2}[:：]\\d{2}$"))) return Decision(false, "timestamp")
        if (c.editable) return Decision(false, "editable-input")
        if (c.screenWidth <= 0 || c.screenHeight <= 0 || c.right <= c.left || c.bottom <= c.top)
            return Decision(false, "invalid-bounds")
        val topLimit = (c.screenHeight * 0.14f).toInt()
        val bottomLimit = c.chatBottom?.coerceIn(topLimit, c.screenHeight) ?: (c.screenHeight * 0.82f).toInt()
        if (c.top < topLimit || c.bottom > bottomLimit) return Decision(false, "outside-chat-band")
        val width = c.right - c.left
        val height = c.bottom - c.top
        if (width < 12 || height < 10) return Decision(false, "control-sized-bounds")
        if (c.clickable && !c.contentDescriptionOnly && c.className.contains("Button", true))
            return Decision(false, "button-node")
        val semantic = c.semanticPath.lowercase()
        val hasMessageHint = messageHints.any { semantic.contains(it) }
        if (c.contentDescriptionOnly && !hasMessageHint)
            return Decision(false, "untrusted-content-description")
        if (c.clickable && !hasMessageHint && height < 28)
            return Decision(false, "clickable-small-control")
        if (text.length == 1 && c.clickable && !hasMessageHint) return Decision(false, "single-character-control")
        if (text.length > 500) return Decision(false, "oversized-text")
        // A normal text node is acceptable only inside the central chat band;
        // content descriptions need explicit message ancestry to avoid button labels.
        return Decision(true, if (hasMessageHint) "message-semantic-path" else "text-node-in-chat-band")
    }

    fun ocrLineAllowed(text: String, left: Int, top: Int, right: Int, bottom: Int,
                       screenWidth: Int, screenHeight: Int, chatBottom: Int? = null): Boolean {
        val value = text.trim()
        if (value.isEmpty() || value in chrome) return false
        if (screenWidth <= 0 || screenHeight <= 0 || right <= left || bottom <= top) return false
        if (top < screenHeight * 0.14f || bottom > (chatBottom ?: (screenHeight * 0.82f).toInt())) return false
        if (right - left < 12 || bottom - top < 10) return false
        if (value.matches(Regex("^\\d{1,2}[:：]\\d{2}$"))) return false
        return true
    }
}