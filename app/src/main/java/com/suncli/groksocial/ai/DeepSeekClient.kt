package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Explicit opt-in DeepSeek Chat Completions client. No request is made unless enabled by the user. */
object DeepSeekClient {
    suspend fun analyze(context: Context, text: String): String = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("local_screen_context", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("deepseek_enabled", false)) return@withContext LocalAiEngine.analyze(context, text)
        val key = DeepSeekSettings.read(context) ?: return@withContext "云端分析已开启，但没有可用的 API Key；请先在设置中保存密钥。"
        val now = System.currentTimeMillis()
        val lastRequest = prefs.getLong("deepseek_last_request_at", 0L)
        if (now - lastRequest < 8000L) {
            return@withContext "云端请求保护：为避免频繁调用和产生额外费用，本次暂显示本机建议。\\n" +
                LocalAiEngine.analyze(context, text)
        }
        prefs.edit().putLong("deepseek_last_request_at", now).apply()
        val connection = (URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 12000
            connection.readTimeout = 35000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject()
                .put("model", "deepseek-chat")
                .put("temperature", 0.5)
                .put("max_tokens", 900)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content",
                        "你是中文私人聊天沟通教练。请区分可观察事实与推测，分析对话语气、可能意图、关系风险和建议行动。最后必须用三行固定格式给出可复制的短回复：自然：……；温和：……；轻松：……。每行只给一条完整消息。尊重对方拒绝和边界，不要把猜测说成事实。"))
                    .put(JSONObject().put("role", "user").put("content",
                        RelationshipProfile.buildPromptContext(context) + "\n[当前聊天上下文]\n" + text.takeLast(6000))))
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                "DeepSeek 请求失败（HTTP $code）：${runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull() ?: "请检查 API Key、余额和网络"}"
            } else {
                JSONObject(response).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content")
                    ?.takeIf { it.isNotBlank() } ?: "DeepSeek 返回了空结果，请稍后重试。"
            }
        } finally {
            connection.disconnect()
        }
    }
}
