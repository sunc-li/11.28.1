package com.suncli.groksocial.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** OpenAI-compatible chat completions client. API credentials stay encrypted on-device. */
object AiClient {
    private const val PREFS = "ai_provider"
    private const val KEY_ALIAS = "grok_social_api_key_v1"

    fun saveConfig(context: Context, endpoint: String, model: String, apiKey: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("endpoint", endpoint.trim().ifBlank { "https://api.x.ai/v1/chat/completions" })
            .putString("model", model.trim().ifBlank { "grok-3-mini" })
            .apply()
        if (apiKey.isNotBlank()) prefs.edit().putString("key", encrypt(apiKey)).apply()
    }

    fun endpoint(context: Context) = context.getSharedPreferences(PREFS, 0)
        .getString("endpoint", "https://api.x.ai/v1/chat/completions") ?: ""
    fun model(context: Context) = context.getSharedPreferences(PREFS, 0)
        .getString("model", "grok-3-mini") ?: ""
    fun isConfigured(context: Context) = context.getSharedPreferences(PREFS, 0)
        .getString("key", null) != null

    fun clearKey(context: Context) {
        context.getSharedPreferences(PREFS, 0).edit().remove("key").apply()
    }

    fun complete(context: Context, messages: List<Pair<String, String>>, imageDataUrl: String? = null): String {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val encrypted = prefs.getString("key", null) ?: error("请先在 AI 设置中填写 API Key")
        val apiKey = decrypt(encrypted)
        val endpoint = endpoint(context)
        require(endpoint.startsWith("https://")) { "为保护密钥，API 地址必须使用 HTTPS" }
        val payloadMessages = JSONArray()
        payloadMessages.put(JSONObject()
            .put("role", "system")
            .put("content", "你是 Grok Social，一名尊重边界、真诚、实用的社交沟通教练。用用户使用的语言回答。先理解用户目标与情绪，调整表达的温度和语气；分析对话时区分可观察事实与推测，解释建议背后的理由；需要时提供自然、简洁、不同语气的回复选项。给出可执行、尊重双方意愿的建议，不鼓励操控、骚扰、情绪操纵或侵犯隐私。"))
        messages.takeLast(20).forEachIndexed { index, (role, content) ->
            val isLastUserMessage = index == messages.takeLast(20).lastIndex && role == "user"
            if (isLastUserMessage && !imageDataUrl.isNullOrBlank()) {
                val parts = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", content))
                    .put(JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", imageDataUrl)))
                payloadMessages.put(JSONObject().put("role", role).put("content", parts))
            } else {
                payloadMessages.put(JSONObject().put("role", role).put("content", content))
            }
        }
        val body = JSONObject()
            .put("model", model(context))
            .put("messages", payloadMessages)
            .put("temperature", 0.7)
            .toString()
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val message = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                error("AI 服务返回 HTTP $code：${message?.takeIf { it.isNotBlank() } ?: response.take(240)}")
            }
            return JSONObject(response).getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message").getString("content").trim()
        } finally {
            connection.disconnect()
        }
    }

    private fun secretKey(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}
