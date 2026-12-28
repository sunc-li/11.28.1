package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Per-contact, user-reported relationship journal stored locally. */
object RelationshipJournal {
    data class Message(val role: String, val text: String, val time: Long)
    data class Profile(
        val contactName: String, val meetingContext: String, val knownDuration: String,
        val contactBasics: String, val interests: String, val interactionPattern: String,
        val latestProgress: String, val userGoal: String, val concerns: String
    )
    private const val PREFS = "relationship_journal"
    private fun key(contact: String): String {
        val encoded = android.util.Base64.encodeToString(
            contact.trim().lowercase().toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING
        )
        return "contact_" + encoded
    }
    private fun messagesKey(contact: String) = key(contact) + "_messages"
    private fun profileKey(contact: String) = key(contact) + "_profile"
    private fun pendingKey(contact: String) = key(contact) + "_pending"

    private val interview = listOf(
        "meetingContext" to "你们是通过什么方式认识的？在哪里认识？",
        "knownDuration" to "你们认识多久了？平时大概多久联系一次？",
        "contactBasics" to "你目前了解对方哪些基本情况？例如年龄段、职业或学习情况、所在城市、目前感情状态。不了解的可以直接说不知道。",
        "interests" to "你知道对方有哪些兴趣爱好、喜欢的话题或明显的性格特点吗？哪些是你亲自了解的，哪些只是推测？",
        "interactionPattern" to "你们平时谁更常主动开启话题？对方会主动找你、提问或提出见面吗？能举一个具体例子吗？",
        "latestProgress" to "最近一次重要互动发生了什么？请尽量按时间说说对方实际说了什么、你怎么回应。",
        "userGoal" to "你希望这段关系接下来往哪个方向发展？你期待的节奏是什么？",
        "concerns" to "目前你最困惑或担心的是什么？有没有对方明确表达过的边界，或你不希望越过的界限？"
    )

    fun profile(context: Context, contact: String): Profile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val j = runCatching { JSONObject(prefs.getString(profileKey(contact), "{}") ?: "{}") }.getOrDefault(JSONObject())
        return Profile(contact, j.optString("meetingContext"), j.optString("knownDuration"),
            j.optString("contactBasics"), j.optString("interests"), j.optString("interactionPattern"),
            j.optString("latestProgress"), j.optString("userGoal"), j.optString("concerns"))
    }

    fun messages(context: Context, contact: String): List<Message> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(messagesKey(contact), "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val item = array.getJSONObject(i)
                Message(item.optString("role"), item.optString("text"), item.optLong("time"))
            }.getOrNull()
        }.takeLast(160)
    }

    private fun addMessage(context: Context, contact: String, role: String, text: String) {
        val all = messages(context, contact).takeLast(159).toMutableList()
        all.add(Message(role, text.take(5000), System.currentTimeMillis()))
        val array = JSONArray()
        all.forEach { array.put(JSONObject().put("role", it.role).put("text", it.text).put("time", it.time)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(messagesKey(contact), array.toString()).apply()
    }

    fun start(context: Context, contact: String) {
        if (contact.isBlank() || messages(context, contact).isNotEmpty()) return
        addMessage(context, contact, "assistant",
            "我是你的关系军师。你亲自告诉我的经历会作为优先资料保存；我从聊天片段看到的内容只作为线索，不会直接当成事实。我们先建立「" + contact + "」的档案。请先用自己的话告诉我：你们目前发展到哪一步？最近发生了什么？")
    }

    fun respond(context: Context, contact: String, userText: String): String {
        val text = userText.trim().take(5000)
        if (text.isBlank() || contact.isBlank()) return "请先选择联系人，再告诉我你们的经历或最近进展。"
        addMessage(context, contact, "user", text)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(key(contact) + "_confirmed", false).apply()
        val pending = prefs.getString(pendingKey(contact), "").orEmpty()
        val p = profile(context, contact)
        val j = JSONObject()
            .put("meetingContext", p.meetingContext).put("knownDuration", p.knownDuration)
            .put("contactBasics", p.contactBasics).put("interests", p.interests)
            .put("interactionPattern", p.interactionPattern).put("latestProgress", p.latestProgress)
            .put("userGoal", p.userGoal).put("concerns", p.concerns)

        if (pending.isNotBlank()) {
            val field = pending.substringBefore("|")
            val old = j.optString(field)
            j.put(field, if (old.isBlank()) text else (old + "\n" + text).take(3000))
            prefs.edit().remove(pendingKey(contact)).apply()
        } else {
            val old = j.optString("latestProgress")
            j.put("latestProgress", (if (old.isBlank()) "" else old + "\n") + "用户进展汇报：" + text)
        }
        j.put("lastUpdated", System.currentTimeMillis())
        prefs.edit().putString(profileKey(contact), j.toString()).apply()

        val updated = profile(context, contact)
        fun value(field: String) = when (field) {
            "meetingContext" -> updated.meetingContext
            "knownDuration" -> updated.knownDuration
            "contactBasics" -> updated.contactBasics
            "interests" -> updated.interests
            "interactionPattern" -> updated.interactionPattern
            "latestProgress" -> updated.latestProgress
            "userGoal" -> updated.userGoal
            "concerns" -> updated.concerns
            else -> ""
        }
        val next = interview.firstOrNull { value(it.first).isBlank() }
        val response = if (next != null) {
            prefs.edit().putString(pendingKey(contact), next.first + "|").apply()
            "我已经把你刚才亲自汇报的内容记入「" + contact + "」档案。为了避免只凭几句话误判，我每次只补问一个关键问题。\n\n" + next.second
        } else {
            "你提供的资料已保存。我们可以继续补充新进展，也可以纠正或更新任何一项。我的分析会区分你确认的事实、可见聊天线索和仍待核实的推测。"
        }
        addMessage(context, contact, "assistant", response)
        return response
    }

    fun summary(context: Context, contact: String): String {
        val p = profile(context, contact)
        val verified = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(key(contact) + "_confirmed", false)
        return listOf(
            "联系人：" + contact,
            "认识方式：" + p.meetingContext.ifBlank { "待补充" },
            "认识时长：" + p.knownDuration.ifBlank { "待补充" },
            "对方基本资料：" + p.contactBasics.ifBlank { "待补充" },
            "兴趣与性格：" + p.interests.ifBlank { "待补充" },
            "互动模式：" + p.interactionPattern.ifBlank { "待补充" },
            "最近进展：" + p.latestProgress.ifBlank { "待补充" },
            "我的目标：" + p.userGoal.ifBlank { "待补充" },
            "顾虑与边界：" + p.concerns.ifBlank { "待补充" },
            "档案核对状态：" + if (verified) "你已确认当前资料" else "待你核对",
            "以上为你主动提供的资料；未核实信息不会当作事实。"
        ).joinToString("\n")
    }

    fun confirm(context: Context, contact: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(key(contact) + "_confirmed", true).apply()
    }
}
