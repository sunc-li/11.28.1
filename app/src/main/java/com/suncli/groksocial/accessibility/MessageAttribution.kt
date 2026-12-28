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
            "发送方", "自己发送", "我发送", "已发送消息", "本人")
        val otherHints = listOf("incoming", "received_message", "message_in",
            "接收消息", "对方发送", "收到的消息", "联系人消息")

        if (meHints.any { hints.contains(it) }) {
            return Result(Sender.ME, 98, "节点语义标记")
        }
        if (otherHints.any { hints.contains(it) }) {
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
}
