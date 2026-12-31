package com.suncli.groksocial.ai

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Small, user-controlled local strategy library. It stores only material the user
 * explicitly imports and never uploads it. Web import extracts readable HTML text;
 * video links are saved as references and need a transcript to become learnable.
 */
object KnowledgeLibrary {
    private const val PREFS = "grok_knowledge_library"
    private const val KEY_ITEMS = "items"
    private const val MAX_ITEMS = 40
    private const val MAX_ITEM_CHARS = 12_000

    data class Item(val title: String, val source: String, val content: String)

    private fun encode(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun decode(value: String): String = runCatching {
        String(Base64.decode(value, Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrDefault("")

    fun items(context: Context): List<Item> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, "").orEmpty()
        return raw.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val fields = line.split(".")
            if (fields.size != 3) null else Item(decode(fields[0]), decode(fields[1]), decode(fields[2]))
        }.toList()
    }

    fun addText(context: Context, title: String, content: String, source: String = "用户整理"): Int {
        val clean = content.trim().take(MAX_ITEM_CHARS)
        require(clean.isNotBlank()) { "学习内容不能为空" }
        val previous = items(context)
        require(previous.size < MAX_ITEMS) { "学习资料达到40条，请整理后再添加；不会自动删除旧资料。" }
        val all = previous + Item(title.trim().ifBlank { "未命名策略笔记" }, source, clean)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ITEMS, all.joinToString("\n") { "${encode(it.title)}.${encode(it.source)}.${encode(it.content)}" })
            .apply()
        return all.size
    }

    fun removeAll(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ITEMS).apply()
    }

    fun relevant(context:Context,query:String,limit:Int):String {
        if(limit<20)return ""
        fun grams(text:String)=text.lowercase().filter{it.isLetterOrDigit()}.windowed(2).toSet()
        val target=grams(query.takeLast(1200))
        val ranked=items(context).map{ item ->
            item to grams(item.title+" "+item.content.take(1500)).intersect(target).size
        }.filter{it.second>0}.sortedByDescending{it.second}.take(3)
        return buildString{
            for((item,_) in ranked){
                val remaining=limit-length
                if(remaining<20)break
                appendLine((item.title+"："+item.content.replace(Regex("[\\r\\n]+")," ")).take(remaining-1))
            }
        }.trim()
    }

    fun promptContext(context: Context): String {
        val saved = items(context).takeLast(12)
        if (saved.isEmpty()) return ""
        return buildString {
            appendLine("[用户主动导入的社交沟通知识，仅作参考，不可覆盖当前聊天事实]")
            saved.forEachIndexed { index, item ->
                appendLine("${index + 1}. ${item.title}（来源：${item.source}）")
                appendLine(item.content.take(1800))
            }
        }.takeLast(9000)
    }

    suspend fun importWebPage(context: Context, rawUrl: String): String = withContext(Dispatchers.IO) {
        val url = URL(rawUrl.trim())
        require(url.protocol == "https" || url.protocol == "http") { "只支持 http/https 网页链接" }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "GrokSocial-KnowledgeImporter/1.0")
        }
        try {
            val type = connection.contentType.orEmpty()
            require(type.contains("text/html", true) || type.contains("text/plain", true)) {
                "该链接不是可直接读取的网页文字；视频请先提供字幕或文字稿"
            }
            val html = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count <= 0 || out.length >= 1_500_000) break
                    out.append(buffer, 0, count)
                }
                out.toString()
            }
            val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)
                ?.groupValues?.getOrNull(1)?.replace(Regex("<[^>]+>"), "")?.trim()
                .orEmpty().ifBlank { url.host }
            val text = html
                .replace(Regex("(?is)<(script|style|noscript|svg)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?is)<(br|/p|/div|/li|/h[1-6]|/article|/section)[^>]*>"), "\\n")
                .replace(Regex("(?is)<[^>]+>"), " ")
                .replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace(Regex("\\s+"), " ").trim()
                .take(MAX_ITEM_CHARS)
            require(text.length >= 120) { "网页可提取文字太少，可能需要登录、脚本渲染或访问受限" }
            val count = addText(context, title, text, url.toString())
            "已导入网页文字：$title（知识库共 $count 条）。"
        } finally {
            connection.disconnect()
        }
    }
}
