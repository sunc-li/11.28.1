package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Explicit opt-in DeepSeek client. Requests are made only when the user enabled DeepSeek. */
object DeepSeekClient {
    suspend fun analyze(context: Context, text: String, mode: String = "reply"): String = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("local_screen_context", Context.MODE_PRIVATE)
        // Hard safety gate: browsing, screen polling and idle timers must never spend API tokens.
        val composeActiveAt = prefs.getLong("compose_active_at", 0L)
        val composeAuthorizationFresh = prefs.getBoolean("compose_active", false) &&
            composeActiveAt > 0L && System.currentTimeMillis() - composeActiveAt <= 5_000L
        if (!composeAuthorizationFresh || mode == "idle") {
            return@withContext if (mode == "idle") LocalAiEngine.suggestIdle(context, text)
            else LocalAiEngine.analyze(context, text)
        }
        if (!prefs.getBoolean("deepseek_enabled", false)) {
            return@withContext LocalAiEngine.analyze(context, text)
        }
        val key = DeepSeekSettings.read(context)
            ?: return@withContext "云端分析已开启，但没有可用的 API Key；请先在设置中保存密钥。"
        val now = System.currentTimeMillis()
        val promptFingerprint = (mode + "|" + text.takeLast(9000)).hashCode().toString()
        val previousFingerprint = prefs.getString("deepseek_last_prompt_fingerprint", "").orEmpty()
        if (promptFingerprint == previousFingerprint) {
            return@withContext prefs.getString("latest_analysis", "").orEmpty()
                .ifBlank { LocalAiEngine.analyze(context, text) }
        }
        val lastRequest = prefs.getLong("deepseek_last_request_at", 0L)
        if (now - lastRequest < 8_000L) {
            return@withContext prefs.getString("latest_analysis", "").orEmpty()
                .ifBlank { LocalAiEngine.analyze(context, text) }
        }
        if (!prefs.getBoolean("compose_active", false)) {
            return@withContext LocalAiEngine.analyze(context, text)
        }
        prefs.edit().putLong("deepseek_last_request_at", now)
            .putString("deepseek_last_prompt_fingerprint", promptFingerprint).apply()

        val systemPrompt = if (mode == "idle") {
            """
            你是实时聊天军师。现在对方已经超过10秒没有发来新消息，用户需要自然地延续对话，而不是重复初次破冰。
            根据聊天记录最后几轮内容，提出3条贴合刚才话题的主动消息。必须引用或延续真实话题，不要凭空编造共同经历、对方资料或情绪。
            若对方刚表达拒绝、不适或想结束聊天，不要建议继续联系，应提醒尊重边界。
            输出格式严格为：
            分析：一句说明为什么适合此时联系
            自然：一条自然、不刻意的消息
            轻松：一条轻松但不油腻的消息
            关心：一条有分寸的关心消息
            不要默认用户或联系人已设置人设/资料卡；资料缺失时按普通人日常交流方式写。
            """.trimIndent()
        } else {
            """
            你是中文实时聊天军师，先判断再起草回复。请只分析当前屏幕可见的最近聊天，不要把系统按钮、输入框提示、应用导航文字当成聊天消息。
            采集文本由本地归属识别器标注为“对方”“我”或“未知”，并附置信度/证据。只有明确标为对方的内容才作为对方发言；“未知”绝不能擅自归到任何一方。OCR和无障碍结果可能不完整，出现冲突时指出冲突，不要猜测。
            重点分析对方最后几句话表达了什么、当前语气和话题、对方可能的需求或意图，以及用户此刻最合适怎么接。优先回应对方刚才的问题或延续当前话题，不要泛泛破冰。
            不需要用户先设置人设或联系人资料卡。资料缺失时默认真诚、自然、有分寸，像正常人聊天。
            将可观察事实、可能推测和未知分开。所谓“意图”只能是有依据的可能解释，不得声称知道对方真实内心。拒绝/不适信号优先尊重边界，不要施压。
            请评估沟通风险等级 1-9（1为低、9为高，仅表示当前对话风险，不是关系成功率），并判断现在适合立即回复、稍等还是停止联系。先给最佳行动，再给候选回复；候选按适合度从高到低排列。
            输出格式严格为：
            意图判断：对方可能想表达什么；注明不确定之处
            风险等级：1-9，并用一句话说明依据
            回复时机：立即回复 / 稍等 / 暂停联系，并说明原因
            最佳动作：这一轮最合适的下一步
            分析：简短解释对方最新消息和当前对话状态
            自然：最推荐的一条可直接发送回复
            温和：第二条更温和的备选回复
            轻松：第三条轻松自然的备选回复
            如果当前内容不是聊天消息或确实无法读到，明确说出原因，不要伪造上下文。
            """.trimIndent()
        }

        val connection = (URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 12000
            connection.readTimeout = 35000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject()
                .put("model", "deepseek-flash")
                .put("temperature", 0.45)
                .put("max_tokens", 1100)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content",
                        RelationshipProfile.buildPromptContext(context) +
                            "\n[消息归属约定：只信任本地标注的发送者及置信度；未知不可猜测。以下是当前可见对话]\n" +
                            text.takeLast(9000))))
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                val error = runCatching { JSONObject(response).optJSONObject("error") }.getOrNull()
                val message = error?.optString("message").orEmpty().ifBlank { response.take(700) }
                val type = error?.optString("type").orEmpty()
                val errorCode = error?.optString("code").orEmpty()
                val requestId = connection.getHeaderField("X-Request-Id")
                    ?: connection.getHeaderField("x-request-id")
                val diagnosis = when (code) {
                    401 -> "密钥认证失败：请确认使用 DeepSeek 官方平台创建的 API Key，并检查是否粘贴完整。"
                    402 -> "账户余额不足：请确认充值到账且充值与 API Key 属于同一账户。"
                    403 -> "访问被拒绝：这不是余额不足的标准错误。请核对 API Key 来源、账号/API访问权限及请求是否经过代理或网关；以服务端错误说明为准。"
                    404 -> "接口或模型不存在：请检查 API 地址和模型名称。"
                    429 -> "请求过于频繁：请稍后重试。"
                    else -> "请根据服务端错误说明检查请求、网络和账户状态。"
                }
                "DeepSeek 请求失败（HTTP $code）\n原因：$message\n错误类型：${type.ifBlank { "未提供" }}\n错误码：${errorCode.ifBlank { "未提供" }}\n处理建议：$diagnosis\n请求编号：${requestId ?: "服务端未提供"}"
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
