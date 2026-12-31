package com.suncli.groksocial.accessibility

/**
 * Conservative sender attribution shared by Accessibility and OCR capture.
 * Ambiguous messages deliberately remain UNKNOWN; screen position alone is not
 * sufficient when neither side has a clearly larger outer margin.
 */
object MessageAttribution {
    enum class Sender(val label: String) {
        OTHER("对方"), ME("我"), UNKNOWN("未知")
    }

    data class Result(
        val sender: Sender,
        val confidence: Int,
        val evidence: String
    )

    fun classify(
        left: Int,
        right: Int,
        screenWidth: Int,
        semanticHints: String = ""
    ): Result {
        if (screenWidth <= 0 || right <= left) {
            return Result(Sender.UNKNOWN, 0, "无有效边界")
        }

        val hints = semanticHints.lowercase()
        val meHints = listOf("outgoing", "sent_message", "message_out", "is_sender",
            "自己发送", "我发送", "已发送消息")
        val otherHints = listOf("incoming", "received_message", "message_in",
            "接收消息", "对方发送", "收到的消息", "联系人消息")

        val outgoing = meHints.any { hints.contains(it) } && !hints.contains("is_sender=false")
        val incoming = otherHints.any { hints.contains(it) } || hints.contains("is_sender=false")
        if (incoming && outgoing) return Result(Sender.UNKNOWN,0,"方向标记冲突")
        if (outgoing) {
            return Result(Sender.ME, 98, "节点语义标记")
        }
        if (incoming) {
            return Result(Sender.OTHER, 98, "节点语义标记")
        }

        val leftMargin = left.toFloat() / screenWidth
        val rightMargin = (screenWidth - right).toFloat() / screenWidth
        val difference = leftMargin - rightMargin

        // Require a meaningful asymmetric margin. Do not classify by text center.
        if (leftMargin >= 0.16f && difference >= 0.12f) {
            return Result(Sender.ME, 78, "右侧靠边气泡几何特征")
        }
        if (rightMargin >= 0.16f && difference <= -0.12f) {
            return Result(Sender.OTHER, 78, "左侧靠边气泡几何特征")
        }
        return Result(Sender.UNKNOWN, 0, "左右边距不足以可靠区分")
    }

    data class Avatar(val left: Int, val top: Int, val right: Int, val bottom: Int)
    fun withAvatar(original: Result, left: Int, right: Int, top: Int, bottom: Int, width: Int, avatars: List<Avatar>): Result {
        if (original.sender != Sender.UNKNOWN || width <= 0) return original
        val nearby = avatars.mapNotNull { a ->
            val size = a.right - a.left
            if (size !in (width / 22)..(width / 5) || a.bottom - a.top !in size * 3 / 4..size * 5 / 4 ||
                top >= a.bottom || bottom <= a.top || kotlin.math.abs(top - a.top) > size) null
            else when {
                a.right <= width * 0.22f && left - a.right in 0..size -> Sender.OTHER
                a.left >= width * 0.78f && a.left - right in 0..size -> Sender.ME
                else -> null
            }
        }.distinct()
        return nearby.singleOrNull()?.let { Result(it, 85, "同一行相邻头像") } ?: original
    }

    fun correctionKey(pkg: String, contact: String, message: String): String =
        "sender_chat_" + java.util.UUID.nameUUIDFromBytes(listOf(pkg, contact, message.trim()).joinToString("\u0000").toByteArray())
}
