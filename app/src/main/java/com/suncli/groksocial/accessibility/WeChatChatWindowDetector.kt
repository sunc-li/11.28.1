package com.suncli.groksocial.accessibility

/** Conversation evidence and viewport-relative composer geometry for the WeChat package. */
object WeChatChatWindowDetector {
    data class Signals(
        val hasBottomComposer: Boolean,
        val hasConversationTitle: Boolean,
        val hasBubbleLikeText: Boolean,
        val hasChatToolbar: Boolean = false,
        val keyboardVisible: Boolean = false,
        val hasMessageSemantics: Boolean = false,
        val hasSearchField: Boolean = false,
        val hasConversationInfo: Boolean = false,
        val hasAnyChatControl: Boolean = false
    )

    data class Decision(val isConversation: Boolean, val reason: String)

    /** All positions use screen pixels in one coordinate space, including an IME-resized root. */
    fun composerAtBottom(top: Int, bottom: Int, viewportTop: Int, viewportBottom: Int, focused: Boolean): Boolean {
        val visibleHeight = viewportBottom - viewportTop
        if (visibleHeight <= 0 || bottom <= top || top < viewportTop || bottom > viewportBottom + 8) return false
        val maxGap = (visibleHeight * if (focused) 0.25f else 0.18f).toInt().coerceAtLeast(8)
        return viewportBottom - bottom <= maxGap && top >= viewportTop + (visibleHeight * 0.30f).toInt()
    }

    /** Control descriptions are stronger evidence than a generic edit field or keyboard. */
    fun toolbarRole(label: String): String? {
        if (label.trim() == "更多按钮") return "more"
        val text = label.trim().replace(" ", "").removeSuffix("，按钮").removeSuffix(",按钮").removeSuffix("按钮")
        return when (text) {
            "切换到按住说话", "切换到语音输入模式", "切换到键盘输入", "切换到语音", "切换到语音输入", "切换到文本输入", "切换到键盘", "切换到文字输入", "按住说话", "语音输入" -> "voice"
            "表情", "表情面板", "打开表情", "切换到表情", "关闭表情" -> "emoji"
            "+", "＋", "加号", "更多功能", "更多功能已折叠", "添加附件" -> "more"
            "发送" -> "send"
            else -> null
        }
    }

    /** OCR may recover a sparse chat tree only after explicit screenshot consent.
     * A real conversation-specific header is required; a generic title/keyboard is not enough.
     * Hidden or misplaced editable nodes do not invalidate that independent evidence.
     */
    fun permitsScopedOcrFallback(signals: Signals): Boolean =
        !signals.hasSearchField && signals.hasConversationTitle && signals.hasConversationInfo

    /** Reserve a composer strip when the edit node is missing or bounds are unusable. */
    fun fallbackComposerTop(viewportTop: Int, viewportBottom: Int, density: Float): Int? {
        val height = viewportBottom - viewportTop
        if (height <= 0 || density <= 0f) return null
        val strip = (84 * density).toInt().coerceAtLeast(1)
        return (viewportBottom - strip).takeIf { it > viewportTop + height * 0.30f }
    }

    fun classify(signals: Signals): Decision {
        if (signals.hasSearchField) return Decision(false, "search-page")
        if (!signals.hasConversationTitle) return Decision(false, "no-conversation-title")
        if (signals.hasBottomComposer)
            return Decision(true, if (signals.hasBubbleLikeText) "composer-title-and-bubble-text" else "composer-and-conversation-title")
        if (signals.hasChatToolbar)
            return Decision(true, "chat-toolbar-and-title")
        if (signals.hasConversationInfo && signals.hasAnyChatControl)
            return Decision(true, "chat-info-and-bottom-control")
        if (signals.hasConversationInfo && signals.hasBubbleLikeText && (signals.hasAnyChatControl || signals.hasMessageSemantics))
            return Decision(true, "chat-info-with-message-evidence")
        if (signals.keyboardVisible && signals.hasBubbleLikeText && signals.hasMessageSemantics)
            return Decision(true, "keyboard-title-and-message-structure")
        return Decision(false, "no-bottom-composer")
    }
}
