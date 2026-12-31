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
        return loadForContact(context, name)
    }

    /** Loads a contact-specific profile without changing the user's selected profile. */
    fun loadForContact(context: Context, contactName: String): Snapshot {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = contactName.trim().take(80)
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


    fun recordInteractionEvidence(context: Context, chatText: String, contactName: String = load(context).contactName) {
        if (contactName.isBlank()) return
        val normalized = chatText.lineSequence()
            .filter { it.startsWith("对方：") || it.startsWith("对方:") }
            .joinToString("\n").takeLast(5000)
        if (normalized.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val evidenceKey = contactKey(contactName) + "evidence_"
        val fingerprint = normalized.hashCode().toString()
        if (prefs.getString(evidenceKey + "fingerprint", "") == fingerprint) return
        val boundary = listOf("不要联系", "别联系", "不想聊", "不舒服", "拒绝", "停止", "别这样").any { it in normalized }
        val positive = listOf("想你", "喜欢你", "爱你", "想见你", "约吗", "一起去", "亲爱的", "宝贝", "❤️", "😘").any { it in normalized }
        val engagement = listOf("你呢", "为什么", "怎么想", "哪天", "什么时候", "最近怎么样", "哈哈", "😂").any { it in normalized }
        val signal = when {
            boundary -> "边界/压力线索：当前可见对话中出现拒绝或不适表达。建议暂停推进并尊重边界。"
            positive && engagement -> "积极互动线索：出现亲近表达及延续交流线索。仍需结合发言者和长期互动判断。"
            positive -> "亲近表达线索：当前对话出现亲昵称呼或积极表达；不能据此直接推断关系承诺。"
            engagement -> "互动延续线索：出现提问或轻松交流表达；还不足以判断好感程度。"
            else -> "当前片段缺少明确关系信号，暂不调整关系判断。"
        }
        prefs.edit().putString(evidenceKey + "fingerprint", fingerprint)
            .putString(evidenceKey + "latest", signal)
            .putLong(evidenceKey + "at", System.currentTimeMillis()).apply()
    }

    fun buildPromptContext(context: Context, contactName: String = load(context).contactName): String {
        val p = loadForContact(context, contactName)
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
            appendLine("[用户主动汇报并长期保存的关系档案]")
            if (p.contactName.isNotBlank()) appendLine(RelationshipJournal.summary(context, p.contactName))
            appendLine("该档案来源为用户主动陈述；若信息不完整，需继续提问，不可将模型推测写成事实。")
            val evidence = context.getSharedPreferences("relationship_profile", Context.MODE_PRIVATE)
                .getString(contactKey(p.contactName) + "evidence_latest", "").orEmpty()
            if (evidence.isNotBlank()) appendLine("最近可见互动线索：$evidence")
            appendLine("请结合上述资料定制表达。将事实、推测和未知分开；不能把亲近度分数当作对方真实好感。给出低压力、尊重对方选择的下一步建议。")
        }
    }
}
