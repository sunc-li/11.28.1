package com.suncli.groksocial.ai

import android.content.Context

/** Local-only persona and per-contact relationship notes. Scores are user estimates, not measured facts. */
object RelationshipProfile {
    private const val PREFS = "relationship_profile"

    data class Snapshot(
        val personaName: String,
        val personaStyle: String,
        val personaGoal: String,
        val personaNotes: String,
        val boundaries: String,
        val contactName: String,
        val relationType: String,
        val relationStage: String,
        val contactNotes: String,
        val warmthScore: Int
    )

    private fun contactKey(name: String): String =
        "contact_" + name.trim().lowercase().hashCode().toString() + "_"

    fun load(context: Context): Snapshot {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = p.getString("selected_contact", "") ?: ""
        val key = contactKey(name)
        return Snapshot(
            p.getString("persona_name", "真诚自然") ?: "真诚自然",
            p.getString("persona_style", "真诚、自然、有分寸") ?: "真诚、自然、有分寸",
            p.getString("persona_goal", "先建立舒适、稳定的交流") ?: "先建立舒适、稳定的交流",
            p.getString("persona_notes", "") ?: "",
            p.getString("boundaries", "尊重拒绝，不操控、不施压、不连续轰炸") ?: "",
            name,
            p.getString(key + "type", "朋友/待了解") ?: "朋友/待了解",
            p.getString(key + "stage", "初识") ?: "初识",
            p.getString(key + "notes", "") ?: "",
            p.getInt(key + "score", 30).coerceIn(0, 100)
        )
    }

    fun save(context: Context, value: Snapshot) {
        val key = contactKey(value.contactName)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit()
            .putString("persona_name", value.personaName.take(40))
            .putString("persona_style", value.personaStyle.take(300))
            .putString("persona_goal", value.personaGoal.take(300))
            .putString("persona_notes", value.personaNotes.take(1200))
            .putString("boundaries", value.boundaries.take(500))
            .putString("selected_contact", value.contactName.take(80))
            .putString(key + "type", value.relationType.take(80))
            .putString(key + "stage", value.relationStage.take(80))
            .putString(key + "notes", value.contactNotes.take(1500))
            .putInt(key + "score", value.warmthScore.coerceIn(0, 100))
            .apply()
        if (value.contactName.isNotBlank()) {
            val names = p.getStringSet("contact_names", emptySet()).orEmpty().toMutableSet()
            names.add(value.contactName.take(80))
            p.edit().putStringSet("contact_names", names).apply()
        }
    }

    fun savedContacts(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("contact_names", emptySet()).orEmpty().toList().sorted()

    fun switchContact(context: Context, current: Snapshot, name: String): Snapshot {
        save(context, current)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("selected_contact", name.take(80)).apply()
        return load(context)
    }

    fun buildPromptContext(context: Context): String {
        val p = load(context)
        return buildString {
            appendLine("[我的人设资料卡]")
            appendLine("当前人设：${p.personaName}")
            appendLine("表达风格：${p.personaStyle}")
            appendLine("沟通目标：${p.personaGoal}")
            if (p.personaNotes.isNotBlank()) appendLine("我的补充资料：${p.personaNotes}")
            if (p.boundaries.isNotBlank()) appendLine("我的边界与原则：${p.boundaries}")
            appendLine("[当前联系人关系卡]")
            appendLine("联系人：${p.contactName.ifBlank { "未命名联系人" }}")
            appendLine("关系类型：${p.relationType}")
            appendLine("关系阶段：${p.relationStage}")
            appendLine("我手动评估的亲近度：${p.warmthScore}/100（主观参考值，不是系统测得的好感概率）")
            if (p.contactNotes.isNotBlank()) appendLine("已知事实/互动记录：${p.contactNotes}")
            appendLine("请结合上述资料定制表达。将事实、推测和未知分开；不能把亲近度分数当作对方真实好感。给出低压力、尊重对方选择的下一步建议。")
        }
    }
}
