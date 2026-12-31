package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** App-private, local only. Explicit review/confirmation is required for every write. */
object PersonalMemoryStore {
    private const val PREFS = "personal_agent_memory_v1"
    private const val KEY = "confirmed_memories"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context): List<PersonalMemory> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            PersonalMemory(item.getString("id"), item.getString("category"), item.getString("text"),
                item.getLong("updatedAt"), item.optBoolean("usableInSuggestions", false))
        }.sortedByDescending { it.updatedAt }
    }

    @Synchronized
    fun save(context: Context, text: String, category: String, use: Boolean, id: String? = null): List<PersonalMemory> {
        val value = text.trim()
        require(value.isNotBlank() && value.length <= 4000) { "记忆应为1至4000字，可拆分多段保存。" }
        require(category in PersonalMemoryRecall.categories) { "分类无效" }
        val existing = load(context)
        require(id == null || existing.any { it.id == id }) { "该条记忆已删除，请重新添加。" }
        val retained = if (id == null) existing else existing.filterNot { it.id == id }
        require(retained.size < 500) { "记忆达到500条，请先整理旧记忆。" }
        val updated = listOf(PersonalMemory(id ?: UUID.randomUUID().toString(), category, value,
            System.currentTimeMillis(), use)) + retained
        persist(context, updated)
        return updated
    }

    @Synchronized
    fun delete(context: Context, id: String): List<PersonalMemory> {
        val updated = load(context).filterNot { it.id == id }
        persist(context, updated)
        return updated
    }

    @Synchronized
    fun clear(context: Context) {
        require(prefs(context).edit().remove(KEY).commit()) { "未能清空记忆" }
    }

    @Synchronized
    fun exportEncrypted(context: Context, password: String): ByteArray =
        PersonalMemoryBackup.encrypt(encode(load(context)).toByteArray(Charsets.UTF_8), password)

    @Synchronized
    fun importEncrypted(context: Context, backup: ByteArray, password: String): List<PersonalMemory> {
        val incoming = JSONArray(PersonalMemoryBackup.decrypt(backup, password).toString(Charsets.UTF_8))
        require(incoming.length() <= 500) { "备份记忆过多。" }
        val known = load(context).associateBy { it.id }.toMutableMap()
        for (index in 0 until incoming.length()) {
            val item = incoming.getJSONObject(index)
            val id = item.getString("id")
            val category = item.getString("category")
            val value = item.getString("text")
            require(id.length in 1..128 && category in PersonalMemoryRecall.categories && value.length in 1..4000)
            val updatedAt = item.getLong("updatedAt").coerceIn(0L, System.currentTimeMillis())
            if (!known.containsKey(id)) {
                // Imported entries are private until the user deliberately enables them.
                known[id] = PersonalMemory(id, category, value, updatedAt, false)
            }
        }
        require(known.size <= 500) { "合并后超过500条，请先整理本机记忆。" }
        val merged = known.values.sortedByDescending { it.updatedAt }
        persist(context, merged)
        return merged
    }

    private fun encode(items: List<PersonalMemory>): String {
        val array = JSONArray()
        items.forEach { memory ->
            array.put(JSONObject().put("id", memory.id).put("category", memory.category)
                .put("text", memory.text).put("updatedAt", memory.updatedAt)
                .put("usableInSuggestions", memory.usableInSuggestions))
        }
        return array.toString()
    }

    private fun persist(context: Context, items: List<PersonalMemory>) {
        require(prefs(context).edit().putString(KEY, encode(items)).commit()) { "未能保存记忆" }
    }

    /** This is called only by the local model path, not DeepSeek. */
    fun suggestionContext(context: Context, query: String, limit: Int): String =
        runCatching { PersonalMemoryRecall.forSuggestions(load(context), query, limit) }.getOrDefault("")
}
