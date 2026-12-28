package com.suncli.groksocial.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.DeepSeekClient
import com.suncli.groksocial.ai.RelationshipProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Reads only content exposed by Android Accessibility APIs. */
class ScreenReaderService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var analysisJob: Job? = null
    private var lastSnapshot: String = ""
    private var lastSourcePackage: String = ""
    private var lastDraft: String = ""
    private var idleGeneration = 0
    private val idleCheck = Runnable {
        val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
        if (!prefs.getBoolean("manual_screen_recognition", false)) return@Runnable
        val root = rootInActiveWindow
        val state = inspectUi(root)
        prefs.edit().putBoolean("input_focused", state.inputFocused).apply()
        if (state.inputText.isBlank() && lastSnapshot.isNotBlank()) {
            val openers = buildIdleOpeners(lastSnapshot)
            prefs.edit().putString("idle_openers", openers)
                .putLong("idle_openers_at", System.currentTimeMillis()).apply()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("capture_state", "无障碍服务已连接，等待可访问文字").apply()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val sourcePackage = event.packageName?.toString().orEmpty()
        if (sourcePackage.isBlank() || sourcePackage == packageName ||
            sourcePackage.contains("inputmethod", true) ||
            sourcePackage.contains("keyboard", true) ||
            sourcePackage == "com.android.systemui") return

        val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
        if (!prefs.getBoolean("manual_screen_recognition", false)) {
            prefs.edit().putString("capture_state", "屏幕识别已关闭；悬浮助手仍在运行").apply()
            return
        }
        if (sourcePackage != lastSourcePackage) {
            lastSourcePackage = sourcePackage
            lastSnapshot = ""
            lastDraft = ""
            prefs.edit().putString("idle_openers", "").putString("image_openers", "")
                .putString("latest_text", "").apply()
        }
        val root = rootInActiveWindow
        val uiState = inspectUi(root)
        prefs.edit().putBoolean("input_focused", uiState.inputFocused).apply()
        if (uiState.inputText != lastDraft) {
            lastDraft = uiState.inputText
            if (lastDraft.isNotBlank()) {
                mainHandler.removeCallbacks(idleCheck)
                prefs.edit().putString("idle_openers", "").apply()
            }
        }

        val collected = mutableListOf<String>()
        runCatching { collectText(event.source, collected, 0) }
        runCatching { collectText(root, collected, 0) }
        val safeLines = collected.map { it.trim() }
            .filter { it.length in 2..500 && !looksSensitive(it) }
            .distinct().take(100)
        val snapshot = safeLines.joinToString("\n")
        updateImageOpeners(snapshot.ifBlank { lastSnapshot }, uiState.imageDescriptions, prefs)
        val screenChanged = snapshot.isNotBlank() && snapshot != lastSnapshot
        if (screenChanged) {
            lastSnapshot = snapshot
            prefs.edit().putString("latest_text", snapshot)
                .putString("source_package", sourcePackage)
                .putString("capture_state", "已读取到屏幕文字")
                .putLong("captured_at", System.currentTimeMillis()).apply()
            sendBroadcast(Intent(ACTION_SCREEN_TEXT_UPDATED).setPackage(packageName))
            scheduleIdleCheck()
            scheduleAnalysis(snapshot, prefs)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            scheduleIdleCheck()
        } else if (snapshot.isBlank()) {
            prefs.edit().putString("capture_state", "无障碍服务运行中，但当前页面没有开放可读取文字").apply()
        }
    }

    private fun scheduleAnalysis(snapshot: String, prefs: android.content.SharedPreferences) {
        analysisJob?.cancel()
        analysisJob = serviceScope.launch {
            delay(650)
            prefs.edit().putString("latest_analysis", "检测到聊天内容，正在分析…").apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
            RelationshipProfile.recordInteractionEvidence(this@ScreenReaderService, snapshot)
            val combinedContext = listOf(
                snapshot,
                prefs.getString("latest_ocr_text", "").orEmpty(),
                prefs.getString("latest_audio_text", "").orEmpty()
            ).filter { it.isNotBlank() }.joinToString("\n")
            runCatching { DeepSeekClient.analyze(this@ScreenReaderService, combinedContext.takeLast(6000)) }
                .onSuccess { result ->
                    prefs.edit().putString("latest_analysis", result)
                        .putLong("analysis_at", System.currentTimeMillis()).apply()
                    sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                }
                .onFailure { error ->
                    runCatching { LocalAiEngine.analyze(this@ScreenReaderService, combinedContext) }
                        .onSuccess { fallback ->
                            prefs.edit().putString("latest_analysis", fallback + "\n（云端调用失败：${error.message ?: "网络或配置问题"}）").apply()
                        }
                }
        }
    }

    private fun scheduleIdleCheck() {
        idleGeneration++
        mainHandler.removeCallbacks(idleCheck)
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("idle_openers", "").apply()
        mainHandler.postDelayed(idleCheck, 10_000L)
    }

    private fun buildIdleOpeners(context: String): String {
        val lower = context.lowercase()
        val starters = when {
            listOf("朋友圈", "动态", "个人主页", "个人资料", "签名").any { it in context } ->
                listOf("刚刚看到你的个人主页/动态，有个细节让我挺好奇的，方便聊聊吗？",
                    "你主页里有些内容挺有意思的，最近有什么值得分享的新鲜事吗？",
                    "看到你的动态，感觉你平时挺有生活情趣的。最近在忙什么？")
            listOf("照片", "图片", "相册", "imageview", "photo").any { it in lower } ->
                listOf("刚看到你分享的照片，感觉挺有故事的，这是在哪里拍的？",
                    "这张照片挺有感觉的，是最近拍的吗？",
                    "照片里的这个地方看起来不错，你会推荐去逛逛吗？")
            else -> listOf("嗨，刚好想到你，今天过得怎么样？",
                "想跟你打个招呼，最近有没有什么开心的事？",
                "刚看到我们聊天窗口还开着，来问候一下：最近忙什么呢？")
        }
        return starters.joinToString("\n") { "• $it" }
    }

    private fun updateImageOpeners(snapshot: String, descriptions: List<String>, prefs: android.content.SharedPreferences) {
        val context = (snapshot + "\n" + descriptions.joinToString("\n")).takeLast(3000)
        val lower = context.lowercase()
        val imageContext = descriptions.isNotEmpty() ||
            listOf("朋友圈", "照片", "图片", "相册", "个人主页", "个人资料", "封面", "photo", "image").any { it in lower }
        if (!imageContext) { prefs.edit().putString("image_openers", "").apply(); return }
        val topic = when {
            listOf("旅行", "旅游", "海边", "山", "风景", "旅行").any { it in context } ->
                listOf("照片里的风景很不错，这是哪里？", "你更喜欢这种自然风景，还是城市旅行？")
            listOf("咖啡", "美食", "餐厅", "蛋糕", "火锅", "吃").any { it in context } ->
                listOf("看到这张美食照片，我先好奇店名了，值得推荐吗？", "你平时也喜欢探索好吃的店吗？")
            listOf("宠物", "猫", "狗", "小狗", "小猫").any { it in context } ->
                listOf("照片里的小家伙好可爱，它叫什么名字？", "它平时也这么活泼吗？")
            else -> listOf("刚看到你分享的内容，最吸引我的是这个细节，能讲讲背后的故事吗？",
                "这张照片挺有感觉的，是最近拍的吗？")
        }
        prefs.edit().putString("image_openers", topic.joinToString("\n") { "• $it" })
            .putLong("image_openers_at", System.currentTimeMillis()).apply()
    }

    private data class UiState(
        val inputFocused: Boolean = false,
        val inputText: String = "",
        val imageDescriptions: List<String> = emptyList()
    )

    private fun inspectUi(root: AccessibilityNodeInfo?): UiState {
        if (root == null) return UiState()
        var focused = false
        var draft = ""
        val descriptions = mutableListOf<String>()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || descriptions.size > 40) return
            val editable = node.isEditable || node.className?.toString()?.contains("EditText", true) == true
            if (editable) {
                if (node.isFocused || node.isAccessibilityFocused) focused = true
                if (draft.isBlank()) draft = node.text?.toString().orEmpty()
            }
            val cls = node.className?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (desc.isNotBlank() && (cls.contains("Image", true) || desc.contains("照片") ||
                    desc.contains("图片") || desc.contains("头像") || desc.contains("相册"))) {
                descriptions.add(desc.take(120))
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return UiState(focused, draft, descriptions.distinct())
    }

    private fun collectText(node: AccessibilityNodeInfo?, output: MutableList<String>, depth: Int) {
        if (node == null || depth > 16 || output.size >= 140) return
        val isInput = node.isPassword || node.isEditable ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
        if (!isInput) {
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(output::add)
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(output::add)
        }
        for (index in 0 until node.childCount) collectText(node.getChild(index), output, depth + 1)
    }

    private fun looksSensitive(value: String): Boolean {
        val text = value.lowercase()
        return text.contains("password") || text.contains("验证码") ||
            text.contains("verification code") || text.contains("信用卡") ||
            text.contains("银行卡") || text.contains("密码")
    }

    private fun fillInput(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun find(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || nodes.size > 100) return
            if (node.isEditable && !node.isPassword) nodes.add(node)
            for (i in 0 until node.childCount) find(node.getChild(i), depth + 1)
        }
        find(root, 0)
        val target = nodes.firstOrNull { it.isFocused } ?: nodes.firstOrNull { it.isAccessibilityFocused } ?: nodes.lastOrNull()
            ?: return false
        return runCatching {
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
    }

    override fun onInterrupt() {
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("capture_state", "无障碍读取被系统中断").apply()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleCheck)
        if (activeInstance === this) activeInstance = null
        analysisJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SCREEN_TEXT_UPDATED = "com.suncli.groksocial.SCREEN_TEXT_UPDATED"
        const val ACTION_ANALYSIS_UPDATED = "com.suncli.groksocial.ANALYSIS_UPDATED"
        @Volatile private var activeInstance: ScreenReaderService? = null

        fun fillFocusedInput(context: android.content.Context, text: String): Boolean {
            return activeInstance?.let { runCatching { it.fillInput(text) }.getOrDefault(false) } ?: false
        }
    }
}
