package com.suncli.groksocial.accessibility

/** Reply suggestions are allowed only for a nonblank latest incoming message. */
object LatestMessageGate {
    private val message = Regex("^(对方|我|未知)[:：]\\s*(.+)$")
    fun canReply(transcript: String): Boolean {
        val last = transcript.lineSequence().mapNotNull { message.matchEntire(it.trim()) }.lastOrNull()
        return last?.groupValues?.get(1) == "对方" && last.groupValues[2].isNotBlank()
    }
}
