package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Explicit, foreground-visible manual scan. No capture is enabled by default or restored after restart. */
object ChatHistoryStore {
    data class Scope(val source: String, val contact: String)
    @Volatile private var session: Scope? = null
    private var lastFrame: List<HistoryMessage> = emptyList()
    private const val PREFS = "visible_chat_history_v1"
    private const val MAX = 2000
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun key(scope: Scope): String = MessageDigest.getInstance("SHA-256")
        .digest((scope.source + "\u0000" + scope.contact).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    fun active(): Scope? = session
    @Synchronized fun start(scope: Scope): Boolean {
        if (scope.source.isBlank() || scope.contact.isBlank()) return false
        session = scope; lastFrame = emptyList()
        return true
    }
    @Synchronized fun stop() { session = null; lastFrame = emptyList() }
    @Synchronized fun stopIfDifferent(scope: Scope) { if (session != null && session != scope) stop() }

    fun scopes(context: Context): List<Scope> = runCatching {
        val arr = JSONArray(prefs(context).getString("index", "[]") ?: "[]")
        (0 until arr.length()).map {
            val ob = arr.getJSONObject(it)
            Scope(ob.getString("source"), ob.getString("contact"))
        }
    }.getOrDefault(emptyList())

    private fun readStrict(context: Context, scope: Scope): List<HistoryMessage> {
        val array = JSONArray(prefs(context).getString("messages_" + key(scope), "[]") ?: "[]")
        return (0 until array.length()).map {
            val ob = array.getJSONObject(it)
            HistoryMessage(ob.getString("sender"), ob.getString("text"), ob.optString("visibleTime"),
                ob.optLong("observedAt"), ob.optBoolean("gapBefore"))
        }
    }
    fun load(context: Context, scope: Scope): List<HistoryMessage> = runCatching { readStrict(context, scope) }.getOrDefault(emptyList())

    @Synchronized fun record(context: Context, scope: Scope, frame: List<HistoryMessage>): Int {
        if (session != scope || frame.isEmpty()) return 0
        val safe = frame.filter { it.sender in setOf("我","对方","未知") && it.text.isNotBlank() }
            .take(60).map { it.copy(text = it.text.take(500), visibleTime = it.visibleTime.take(30)) }
        if (safe.isEmpty()) return 0
        val signature = safe.map { it.copy(observedAt = 0L, gapBefore = false) }
        if (signature == lastFrame) return load(context,scope).size
        lastFrame = signature
        val before = try { readStrict(context,scope) } catch (_: Exception) { stop(); return 0 }
        if (before.size >= MAX) { stop(); return before.size }
        val merged = ChatHistoryCore.merge(before, safe, MAX)
        if (merged.messages != before) persist(context, scope, merged.messages)
        if (merged.messages.size >= MAX) stop()
        return merged.messages.size
    }

    @Synchronized fun enrichOcr(context: Context, scope: Scope, rows: List<HistoryMessage>): Int {
        if (session != scope) return 0
        val old = try { readStrict(context,scope) } catch (_: Exception) { stop(); return 0 }
        val merged = ChatHistoryCore.enrichVisibleTimes(old, rows)
        if (merged != old) persist(context, scope, merged)
        return merged.size
    }
    private fun persist(context: Context, scope: Scope, messages: List<HistoryMessage>) {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(JSONObject().put("sender",m.sender).put("text",m.text).put("visibleTime",m.visibleTime)
                .put("observedAt",m.observedAt).put("gapBefore",m.gapBefore))
        }
        val index = JSONArray()
        (scopes(context) + scope).distinct().forEach {
            index.put(JSONObject().put("source",it.source).put("contact",it.contact))
        }
        prefs(context).edit().putString("messages_" + key(scope), arr.toString()).putString("index", index.toString()).apply()
    }

    fun reviewNote(context: Context, scope: Scope): String = prefs(context).getString("review_" + key(scope), "").orEmpty()
    fun saveReviewNote(context: Context, scope: Scope, text: String) =
        prefs(context).edit().putString("review_" + key(scope), text.trim().take(1000)).commit()
    @Synchronized fun clear(context: Context, scope: Scope): Boolean {
        if (session == scope) stop()
        val index = JSONArray()
        scopes(context).filterNot { it == scope }.forEach {
            index.put(JSONObject().put("source",it.source).put("contact",it.contact))
        }
        return prefs(context).edit().remove("messages_" + key(scope)).remove("review_" + key(scope))
            .putString("index",index.toString()).commit()
    }
}
