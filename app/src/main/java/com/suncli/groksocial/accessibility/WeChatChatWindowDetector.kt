package com.suncli.groksocial.accessibility

/** Conservative conversation-page gate for the WeChat package. */
object WeChatChatWindowDetector {
    data class Signals(
        val hasBottomComposer: Boolean,
        val hasConversationTitle: Boolean,
        val hasBubbleLikeText: Boolean
    )

    data class Decision(val isConversation: Boolean, val reason: String)

    fun classify(signals: Signals): Decision {
        if (!signals.hasBottomComposer) return Decision(false, "no-bottom-composer")
        if (signals.hasConversationTitle && signals.hasBubbleLikeText)
            return Decision(true, "composer-title-and-bubble-text")
        if (signals.hasConversationTitle)
            return Decision(true, "composer-and-conversation-title")
        return Decision(false, "insufficient-conversation-evidence")
    }
}