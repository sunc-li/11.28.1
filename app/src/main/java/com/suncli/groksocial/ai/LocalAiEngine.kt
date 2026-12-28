package com.suncli.groksocial.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Private, on-device social conversation analysis.
 * No API key, provider account, or user-supplied endpoint is required.
 * The model is downloaded once to app-private storage and then runs offline.
 */
object LocalAiEngine {
    private const val MODEL_NAME = "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
    private const val MODEL_URL =
        "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/$MODEL_NAME"
    private const val PREFS = "local_ai_model"
    @Volatile private var engine: Engine? = null

    fun modelFile(context: Context): File =
        File(File(context.filesDir, "models"), MODEL_NAME)

    fun isModelReady(context: Context): Boolean = modelFile(context).let {
        it.exists() && it.length() > 300L * 1024L * 1024L
    }

    fun downloadProgress(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("downloaded", 0L)

    suspend fun ensureModel(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        withContext(Dispatchers.IO) {
            val target = modelFile(context)
            if (isModelReady(context)) return@withContext
            target.parentFile?.mkdirs()
            val partial = File(target.parentFile, "$MODEL_NAME.part")
            val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 90_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            try {
                connection.connect()
                check(connection.responseCode in 200..299) {
                    "本地模型下载失败：HTTP ${connection.responseCode}"
                }
                val total = connection.contentLengthLong
                var downloaded = 0L
                connection.inputStream.use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        var count: Int
                        while (input.read(buffer).also { count = it } >= 0) {
                            if (count == 0) continue
                            output.write(buffer, 0, count)
                            downloaded += count
                            if (downloaded % (8L * 1024L * 1024L) < buffer.size) {
                                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                    .edit().putLong("downloaded", downloaded).apply()
                                onProgress(downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
                check(partial.length() > 300L * 1024L * 1024L) {
                    "模型文件不完整，请检查网络后重试"
                }
                target.delete()\n                check(partial.renameTo(target)) { "无法保存本地模型文件" }
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putLong("downloaded", target.length()).putBoolean("ready", true).apply()
                onProgress(target.length(), target.length())
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun analyze(context: Context, chatContext: String): String = withContext(Dispatchers.IO) {
        require(chatContext.isNotBlank()) { "没有识别到可分析的聊天文字" }
        check(isModelReady(context)) { "本地 AI 模型尚未下载，请先在应用首页完成首次下载" }
        val activeEngine = engine ?: synchronized(this@LocalAiEngine) {
            engine ?: Engine(
                EngineConfig(
                    modelPath = modelFile(context).absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.absolutePath,
                )
            ).also {
                it.initialize()
                engine = it
            }
        }
        val config = ConversationConfig(
            systemInstruction = Contents.of(
                "你是手机上的实时社交沟通助手。用简体中文回答。根据聊天上下文分析对方表达的语气、可能的关注点和对话走向；严格区分事实与推测，不给对方贴心理诊断标签。给出一条自然、真诚、尊重边界的回复建议，简短、可直接参考，不操控、不施压、不鼓励骚扰。"
            ),
            samplerConfig = SamplerConfig(temperature = 0.45, topK = 20, topP = 0.85),
        )
        activeEngine.createConversation(config).use { conversation ->
            val answer = StringBuilder()
            conversation.sendMessageStream(
                "请分析以下最近聊天内容，先简要说明语气和关注点，再给出推荐回复：\n\n$chatContext"
            ).collect { message ->
                if (message.finishReason == null) answer.append(message.text)
            }
            answer.toString().trim().ifBlank { "暂时无法生成建议，请稍后再试。" }
        }
    }

    fun close() {
        synchronized(this) {
            engine?.close()
            engine = null
        }
    }
}
