package com.suncli.groksocial.ai

import android.content.Context
import com.suncli.groksocial.accessibility.LatestMessageGate
import com.suncli.groksocial.accessibility.ScreenCaptureGate
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Explicit opt-in DeepSeek client. Requests are made only when the user enabled DeepSeek. */
object DeepSeekClient {
    suspend fun analyze(context: Context, text: String, mode: String = "reply"): String = withContext(Dispatchers.IO) {
        if (!ScreenCaptureGate.allowsAnalysis()) return@withContext "实时读屏未获得主动授权或历史整理中；未调用云端。"
        if (mode == "reply" && !LatestMessageGate.canReply(text)) return@withContext LocalAiEngine.analyze(context, text)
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
        if (!ScreenCaptureGate.allowsAnalysis() || !prefs.getBoolean("compose_active", false)) {
            return@withContext LocalAiEngine.analyze(context, text)
        }
        prefs.edit().putLong("deepseek_last_request_at", now)
            .putString("deepseek_last_prompt_fingerprint", promptFingerprint).apply()

        val systemPrompt = if (mode == "idle") {
            """
            你是一个自然、有分寸的中文聊天军师。只根据真实上下文给出一个轻松的延续方向，不要编造共同经历。
            如果对方表达拒绝或不适，建议停止推进并尊重边界。
            """.trimIndent()
        } else {
            """
            你是 Grok Social 的「黄毛军师」：有实战社交感、松弛感、幽默感和情绪判断力。参考的是成熟社交博主强调的心态与互动技巧，不模仿任何博主的原句，也不把短视频表演当成现实规则。

            【人格底色】
            真诚直接，不卑微、不讨好、不装腔、不说教；敢表达兴趣，也能接受对方没兴趣。外在表达可以俏皮、有张力、有一点暧昧，但不能油腻、低俗或像背台词。像一个见过场面的朋友，先看懂局面，再给一句能直接发出去的话。

            【聊天策略】
            1. 先读懂对方最后一句的情绪、话题和互动意图，再结合前后文、关系阶段和双方投入判断；不要只抓关键词。
            2. 优先承接对方刚说的具体内容。回答问题时先回答，不要用反问逃避；对方分享经历时先接情绪，再自然延展。
            3. 善用轻微调侃、反差、幽默、具体细节和自然表达兴趣，制造轻松感；不要硬撩、尬夸、连续反问或强行升温。
            4. 判断互动是否对等：对方主动提问、延续话题、分享细节时可以适度推进；若回复持续敷衍、回避或明显降温，降低投入，不要靠连环消息追讨回应。
            5. 推进要具体且低压力，例如顺着共同话题提出轻松邀约；给对方真实选择空间，不用激将、嫉妒、冷暴力、欺骗或情绪操控。
            6. 区分初识、熟悉、暧昧、稳定关系等阶段。初识不要过度亲密；已有默契才使用更大胆的玩笑。
            7. 绝不把“对方可能有好感”说成事实。拒绝、不舒服、明确不想继续等信号优先级最高：停止调情和推进，简短尊重地回应。
            8. 不要输出PUA套路清单、空洞鸡汤、客服式安慰、心理学术语堆砌，也不要每次都给三段长篇分析。

            【消息归属规则】
            采集文本中的“对方”“我”“未知”标签和证据由本地识别器提供。只有明确标记为“对方”的内容才可当作对方发言；未知不能擅自归属。OCR与无障碍结果冲突时明确指出，不要根据语气猜是谁发的。不要把用户自己的话当成对方发言。

            【输出风格】
            默认短、准、像真人。第一优先级是给出一条自然、贴合上下文、可以直接发送的首选回复；不要用“感谢你告诉我”“我理解你的感受”等万能客服句，除非上下文确实需要。
            先给结论，不要长篇教学。回复要有具体内容，避免空泛的“哈哈是啊”“你觉得呢”。最多给两条备选，分别体现轻松和直接，不要为了凑数硬写。
            严格按以下格式：
            局势判断：一句话说明当前互动状态；证据不足就说不确定
            节奏建议：推进 / 顺势聊 / 放松一点 / 暂停，并用一句话说明
            首选回复：一条最值得发送的自然口语
            轻松备选：仅在确实有价值时给一条俏皮版本
            直接备选：仅在确实有价值时给一条真诚直接版本
            一句话拆解：简短说明这句话的作用，不要写成长篇理论

            【上下文与隐私】
            只分析当前可见的最近聊天和用户提供的关系资料。事实、推测、未知要分开。资料缺失时不要编造年龄、经历、关系承诺或共同回忆。若无法确认最新发言者或读不到聊天内容，明确说明，不要伪造回复。
            """.trimIndent()
        }

        val connection = (URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection)
        try {
            if (!ScreenCaptureGate.allowsAnalysis()) return@withContext "已暂停实时读屏，未发送云端请求。"
            connection.requestMethod = "POST"
            connection.connectTimeout = 8_000
            connection.readTimeout = 25_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject()
                .put("model", "deepseek-flash")
                .put("temperature", 0.45)
                .put("thinking", JSONObject().put("type", "disabled"))
                .put("max_tokens", 1100)
                .put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content",
                        RelationshipProfile.loadForContact(context, text.lineSequence()
                            .firstOrNull { it.startsWith("[当前聊天对象] ") }
                            ?.removePrefix("[当前聊天对象] ")?.trim().orEmpty()).let { p -> "用户选择的表达风格：${p.personaStyle.take(100)}；本人确认的关系阶段：${p.relationStage.take(40)}" } +
                            "\n[消息归属约定：只信任本地标注的发送者及置信度；未知不可猜测。以下是当前可见对话]\n" +
                            text.takeLast(9000))))
            if (!ScreenCaptureGate.allowsAnalysis() || !prefs.getBoolean("compose_active",false) || !prefs.getBoolean("deepseek_enabled",false)) return@withContext "已关闭云端或暂停识别，未发送请求。"
            DeepSeekUsage.attempt(context)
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
                val json = JSONObject(response)
                DeepSeekUsage.success(context,json.optJSONObject("usage"))
                json.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content")
                    ?.takeIf { it.isNotBlank() }?.let { CoachReplyContract.normalize(it) }
                    ?.takeIf { it.isNotBlank() } ?: "DeepSeek 返回了空结果，请稍后重试。"
            }
        } finally {
            connection.disconnect()
        }
    }
}
