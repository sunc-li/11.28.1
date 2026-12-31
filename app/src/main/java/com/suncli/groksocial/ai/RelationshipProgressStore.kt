package com.suncli.groksocial.ai

import android.content.Context
import java.security.MessageDigest

/** User-confirmed discussion markers, scoped to the chosen contact. Never inferred automatically. */
object RelationshipProgressStore {
    private fun key(contact: String): String = MessageDigest.getInstance("SHA-256")
        .digest(contact.trim().lowercase().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    fun load(context: Context, contact: String): Set<String> {
        if (contact.isBlank()) return emptySet()
        return context.getSharedPreferences("relationship_discussion_progress", Context.MODE_PRIVATE)
            .getStringSet(key(contact), emptySet()).orEmpty().toSet()
            .intersect(RelationshipTree.branches.map { it.id }.toSet())
    }
    fun confirmedAt(context: Context, contact: String, branchId: String): Long =
        if (contact.isBlank()) 0L else context.getSharedPreferences("relationship_discussion_progress", Context.MODE_PRIVATE)
            .getLong(key(contact) + ":" + branchId, 0L)
    @Synchronized
    fun mark(context: Context, contact: String, branchId: String, confirmed: Boolean): Set<String> {
        require(contact.isNotBlank() && RelationshipTree.branches.any { it.id == branchId })
        val set = load(context, contact).toMutableSet()
        if (confirmed) set.add(branchId) else set.remove(branchId)
        require(context.getSharedPreferences("relationship_discussion_progress", Context.MODE_PRIVATE)
            .edit().putStringSet(key(contact), set.toSet()).apply {
                if (confirmed) putLong(key(contact) + ":" + branchId, System.currentTimeMillis())
                else remove(key(contact) + ":" + branchId)
            }.commit()) { "保存进度失败" }
        return set
    }
}
