package com.suncli.groksocial.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.DeepSeekClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Reads only Android accessibility text; analysis runs locally after user authorization. */
class ScreenReaderService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var analysisJob: Job? = null
    private var lastSnapshot: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("capture_state", "无障碍服务已连接，等待可访问文字").apply()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val sourcePackage = event.packageName?.toString().orEmpty()
        if (sourcePackage.isBlank() || sourcePackage == packageName) return

        val collected = mutableListOf<String>()
        // Some apps expose text on the event source but not in rootInActiveWindow.
        runCatching { collectText(event.source, collected, 0) }
        runCatching { collectText(rootInActiveWindow, collected, 0) }
        val safeLines = collected.map { it.trim() }
            .filter { it.length in 2..500 && !looksSensitive(it) }
            .distinct().take(80)
        val snapshot = safeLines.joinToString("\n")
        if (snapshot.isBlank() || snapshot == lastSnapshot) {
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
                .putString("capture_state", "无障碍服务运行中，但当前应用没有向系统开放可读取的文字").apply()
            return
        }
        lastSnapshot = snapshot

        val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
        prefs.edit().putString("latest_text", snapshot)
            .putString("source_package", sourcePackage)
            .putString("capture_state", "已读取到屏幕文字")
            .putLong("captured_at", System.currentTimeMillis()).apply()
        sendBroadcast(Intent(ACTION_SCREEN_TEXT_UPDATED).setPackage(packageName))

        analysisJob?.cancel()
        analysisJob = serviceScope.launch {
            delay(650)
            if (!LocalAiEngine.isModelReady(this@ScreenReaderService)) {
                prefs.edit().putString("latest_analysis", "本地 AI 模型尚未准备好，请先打开助手完成首次模型下载。").apply()
                sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                return@launch
            }
            prefs.edit().putString("latest_analysis", "检测到聊天内容，正在本机分析…").apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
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
                    prefs.edit().putString("latest_analysis", "本机分析暂不可用：${error.message ?: "请稍后重试"}").apply()
                    sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                }
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, output: MutableList<String>, depth: Int) {
        if (node == null || depth > 14 || output.size >= 100) return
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

    override fun onInterrupt() {
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("capture_state", "无障碍读取被系统中断").apply()
    }

    override fun onDestroy() {
        analysisJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SCREEN_TEXT_UPDATED = "com.suncli.groksocial.SCREEN_TEXT_UPDATED"
        const val ACTION_ANALYSIS_UPDATED = "com.suncli.groksocial.ANALYSIS_UPDATED"
    }
}
