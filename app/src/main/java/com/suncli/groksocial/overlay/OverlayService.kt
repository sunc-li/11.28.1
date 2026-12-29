package com.suncli.groksocial.overlay

import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.accessibility.AnalysisState
import com.suncli.groksocial.ai.LocalModelRuntime
import com.suncli.groksocial.CloudMascotView
import com.suncli.groksocial.ai.RelationshipProfile
import com.suncli.groksocial.ai.RelationshipRoadmap
import com.suncli.groksocial.ai.RelationshipTree
import com.suncli.groksocial.ai.RelationshipProgressStore
import com.suncli.groksocial.ai.CoachReplyContract
import kotlin.math.abs

/** Resizable, collapsible chat coach. The non-panel screen remains touch-through. */
class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var body: LinearLayout? = null
    private var content: TextView? = null
    private var suggestions: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var collapsed = false
    private var expandedHeight = 0
    private val handler = Handler(Looper.getMainLooper())
    private var lastRenderedSuggestions = ""
    private var screenRecognitionButton: Button? = null
    private var mascot: CloudMascotView? = null
    private var collapseButtonView: Button? = null
    private var stageTopicText: TextView? = null
    private var stageCopy: Button? = null
    private var stageMark: Button? = null
    private var stageCandidate: RelationshipTree.Branch? = null
    private var stageContact = ""

    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
            val analysis = prefs.getString("latest_analysis", "").orEmpty()
            val idle = prefs.getString("idle_openers", "").orEmpty()
            val mode = prefs.getString("suggestion_mode", "reply").orEmpty()
            val inputFocused = prefs.getBoolean("input_focused", false)
            val recognitionOn = prefs.getBoolean("manual_screen_recognition", false)
            val reauthorizeOcr = prefs.getBoolean("ocr_reauthorization_needed", false)
            screenRecognitionButton?.text = when {
                recognitionOn -> "关闭截图识别"
                reauthorizeOcr -> "重新授权截图"
                else -> "开启截图识别"
            }

            val detectedContact = prefs.getString("contact_display_name", "").orEmpty()
            val relationship = RelationshipProfile.loadForContact(this@OverlayService, detectedContact)
            val visibleContact = detectedContact.ifBlank { "正在识别…" }
            val captureState = prefs.getString("capture_state", "等待读取当前聊天窗口").orEmpty()
            val accessibilityCount = prefs.getInt("accessibility_message_candidates", 0)
            val ocrCount = prefs.getInt("ocr_message_candidates", 0)
            val ocrState = prefs.getString("ocr_state", "截图识别未启动").orEmpty()
            val profileHeader = "当前聊天：$visibleContact\n人设：${relationship.personaName} · 关系阶段：${relationship.relationStage}\n识别状态：$captureState\n截图状态：$ocrState\n候选消息：无障碍 $accessibilityCount · OCR $ocrCount\n\n"
            val composeActive = prefs.getBoolean("compose_active", false)
            val analysisStartedAt = prefs.getLong("analysis_started_at", 0L)
            val analysisAge = if (analysisStartedAt > 0L) System.currentTimeMillis() - analysisStartedAt else 0L
            val state = prefs.getString("analysis_state", AnalysisState.IDLE)
            val actualAnalysis = analysisStartedAt > 0L && analysisAge in 0L..60_000L &&
                (state == AnalysisState.LOCAL_RUNNING || state == AnalysisState.CLOUD_PENDING ||
                    (state == AnalysisState.LOCAL_READY && LocalModelRuntime.state.value.status == LocalModelRuntime.Status.GENERATING))
            mascot?.thinking = actualAnalysis
            val text = when {
                analysis.isNotBlank() -> analysis
                !prefs.getString("latest_text", null).isNullOrBlank() && !composeActive ->
                    "已读取到聊天内容，正在本地分析；云端增强仅在输入框和键盘就绪时触发。"
                !prefs.getString("latest_text", null).isNullOrBlank() && analysisAge > 30_000L ->
                    "分析超过30秒仍未完成。请检查网络、DeepSeek API Key 和输入框权限，然后重新触发分析。"
                !prefs.getString("latest_text", null).isNullOrBlank() ->
                    "已读取到聊天内容，正在生成建议…"
                else -> "暂时没有读取到聊天文字。请查看上方识别状态与候选数；若系统撤回截图授权，可点重新授权截图。"
            }
            content?.text = (profileHeader + text).take(2600)
            val chat = prefs.getString("latest_text", "").orEmpty()
            val roadmap = RelationshipRoadmap.evaluate(relationship.relationStage, chat)
            val marks = RelationshipProgressStore.load(this@OverlayService, detectedContact)
            val plan = RelationshipTree.plan(roadmap.phase, chat, marks)
            val latestIncoming = chat.lineSequence().lastOrNull { it.startsWith("对方：") || it.startsWith("我：") || it.startsWith("未知：") }.orEmpty()
            stageCandidate = if (detectedContact.isNotBlank() && latestIncoming.startsWith("对方：")) plan.nextTopic else null
            stageContact = detectedContact
            stageTopicText?.text = if (detectedContact.isBlank()) "关系阶段：联系人未确认"
                else "关系阶段：${roadmap.step.label} · 讨论进度 ${plan.confirmedCount}/${plan.totalCount}\n" +
                    (stageCandidate?.let { "阶段话题：${it.title}\n要了解：${it.question}\n表达参考：${it.reply}\n下一步：${it.next}" }
                        ?: roadmap.evidence)
            stageCopy?.isEnabled = stageCandidate != null
            stageMark?.isEnabled = stageCandidate != null

            val source = if (mode == "idle" && idle.isNotBlank()) idle else analysis
            val suggestionLines = extractSuggestionLines(source)
            val title = if (mode == "idle" && idle.isNotBlank()) {
                "对方超过10秒未发新消息 · 自然延续话题"
            } else {
                "针对对方最新消息 · 回复建议"
            }
            val suggestionText = suggestionLines.joinToString("\n")
            if (suggestionText != lastRenderedSuggestions) {
                lastRenderedSuggestions = suggestionText
                renderSuggestions(suggestionText, inputFocused, title)
            } else updateFillLabels(inputFocused)
            handler.postDelayed(this, 650)
        }
    }

    private fun extractSuggestionLines(raw: String): List<String> =
        CoachReplyContract.replyOptions(raw)

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        startAsForegroundService()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val dp = { value: Int -> (value * density).toInt() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(0x99303038.toInt())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0x77FFFFFF)
            }
            elevation = dp(10).toFloat()
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "军师 · 实时建议"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(4), 0, dp(4), 0)
        }
        mascot = CloudMascotView(this)
        header.addView(mascot, LinearLayout.LayoutParams(dp(30), dp(30)))
        header.addView(title, LinearLayout.LayoutParams(0, dp(38), 1f))
        val correctionButton = Button(this).apply {
            text = "纠正归属"; textSize = 10f; minWidth = dp(62); setPadding(0, 0, 0, 0)
            setOnClickListener {
                val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
                val latestLine = prefs.getString("latest_text", "").orEmpty()
                    .lineSequence().map { it.trim() }.lastOrNull { it.isNotBlank() }.orEmpty()
                val message = when {
                    latestLine.startsWith("对方：") -> latestLine.removePrefix("对方：")
                    latestLine.startsWith("我：") -> latestLine.removePrefix("我：")
                    latestLine.startsWith("未知：") -> latestLine.removePrefix("未知：")
                    latestLine.startsWith("对方:") -> latestLine.removePrefix("对方:")
                    latestLine.startsWith("我:") -> latestLine.removePrefix("我:")
                    latestLine.startsWith("未知:") -> latestLine.removePrefix("未知:")
                    else -> ""
                }.replace(Regex("[\\r\\n\\t ]+"), " ").trim()
                if (message.isBlank() || message.startsWith("[当前聊天对象]")) {
                    Toast.makeText(this@OverlayService, "暂时没有可纠正的最新消息", Toast.LENGTH_SHORT).show()
                } else {
                    val key = "sender_override_${message.hashCode()}"
                    val dialog = AlertDialog.Builder(this@OverlayService)
                        .setTitle("这条消息是谁发送的？")
                        .setItems(arrayOf("对方发送", "我发送", "无法确定")) { _, which ->
                            val value = when (which) {
                                0 -> "OTHER"
                                1 -> "ME"
                                else -> "UNKNOWN"
                            }
                            prefs.edit().putString(key, value).apply()
                            ScreenReaderService.requestCapture()
                            Toast.makeText(this@OverlayService, "已保存归属纠正，正在重新识别当前聊天", Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton("取消", null)
                        .create()
                    // This dialog is launched from a Service, not an Activity.
                    // Give it an overlay window type explicitly; otherwise Android
                    // may reject the application-dialog token and destroy the overlay.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                    } else {
                        @Suppress("DEPRECATION")
                        dialog.window?.setType(WindowManager.LayoutParams.TYPE_PHONE)
                    }
                    dialog.show()
                }
            }
        }
        header.addView(correctionButton, LinearLayout.LayoutParams(dp(62), dp(36)))
        screenRecognitionButton = Button(this).apply {
            text = if (getSharedPreferences("local_screen_context", MODE_PRIVATE)
                    .getBoolean("manual_screen_recognition", false)) "关闭截图识别" else "开启截图识别"
            textSize = 10f; minWidth = dp(70); setPadding(0, 0, 0, 0)
            setOnClickListener {
                val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
                val active = prefs.getBoolean("manual_screen_recognition", false)
                if (active) {
                    prefs.edit().putBoolean("manual_screen_recognition", false)
                        .putBoolean("ocr_reauthorization_needed", false)
                        .putString("ocr_state", "你已手动关闭屏幕识别；悬浮助手继续运行").apply()
                    stopService(Intent(this@OverlayService, com.suncli.groksocial.capture.ScreenOcrService::class.java))
                    text = "开启截图识别"
                    Toast.makeText(this@OverlayService, "截图识别已关闭；无障碍聊天文字读取仍独立运行", Toast.LENGTH_SHORT).show()
                } else {
                    val launch = Intent(this@OverlayService, com.suncli.groksocial.MainActivity::class.java).apply {
                        action = com.suncli.groksocial.MainActivity.ACTION_REQUEST_SCREEN_CAPTURE
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    startActivity(launch)
                }
            }
        }
        header.addView(screenRecognitionButton, LinearLayout.LayoutParams(dp(76), dp(36)))
        val collapseButton = Button(this).apply {
            text = "收起"; textSize = 10f; minWidth = dp(48); setPadding(0, 0, 0, 0)
            setOnClickListener { setCollapsed(true) }
        }
        val close = Button(this).apply {
            text = "×"; textSize = 18f; minWidth = dp(38); setPadding(0, 0, 0, 0)
            setOnClickListener { stopSelf() }
        }
        collapseButtonView = collapseButton
        header.addView(collapseButton, LinearLayout.LayoutParams(dp(48), dp(36)))
        header.addView(close, LinearLayout.LayoutParams(dp(38), dp(36)))
        root.addView(header)
        attachDrag(header)
        val voiceCoach = Button(this).apply {
            text = "语音问军师"
            textSize = 12f
            setOnClickListener {
                val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
                val launch = Intent(this@OverlayService, com.suncli.groksocial.RelationshipCoachActivity::class.java)
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_CURRENT_CHAT, true)
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_CONTACT,
                        prefs.getString("contact_display_name", "").orEmpty())
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_SNAPSHOT,
                        prefs.getString("latest_text", "").orEmpty().take(12000))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            }
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body!!.addView(voiceCoach, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)))
        val hint = TextView(this).apply {
            text = "面板外可直接操作底层应用 · 拖右下角可调整大小"
            textSize = 10f; setTextColor(0xCCFFFFFF.toInt()); setPadding(dp(4), 0, 0, dp(4))
        }
        body!!.addView(hint)
        val scroll = ScrollView(this).apply { isFillViewport = false }
        val scrollContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = TextView(this).apply {
            text = "等待识别聊天消息…"
            textSize = 12f; setTextColor(0xFFFFFFFF.toInt())
            setLineSpacing(dp(2).toFloat(), 1.02f)
            setPadding(dp(4), dp(2), dp(4), dp(5))
        }
        scrollContent.addView(content)
        suggestions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scrollContent.addView(suggestions)
        stageTopicText = TextView(this).apply {
            text = "关系阶段：等待读取"; textSize = 11f; setTextColor(0xffdbeeff.toInt()); setPadding(dp(4),dp(5),dp(4),dp(4))
        }
        scrollContent.addView(stageTopicText)
        val stageActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stageCopy = Button(this).apply {
            text = "复制阶段话题"; textSize = 10f; isEnabled = false
            setOnClickListener {
                val branch = stageCandidate ?: return@setOnClickListener
                val current = getSharedPreferences("local_screen_context", MODE_PRIVATE).getString("contact_display_name", "")
                if (current != stageContact || stageContact.isBlank()) return@setOnClickListener
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("阶段话题", branch.reply))
                Toast.makeText(this@OverlayService, "已复制参考表达，按真实情况发送", Toast.LENGTH_SHORT).show()
            }
        }
        stageMark = Button(this).apply {
            text = "标记已聊清"; textSize = 10f; isEnabled = false
            setOnClickListener {
                val branch = stageCandidate ?: return@setOnClickListener
                val current = getSharedPreferences("local_screen_context", MODE_PRIVATE).getString("contact_display_name", "")
                if (current != stageContact || stageContact.isBlank()) return@setOnClickListener
                runCatching { RelationshipProgressStore.mark(this@OverlayService, stageContact, branch.id, true) }
                    .onSuccess { Toast.makeText(this@OverlayService, "已记录讨论进度；未确认关系", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this@OverlayService, "记录失败，请重试", Toast.LENGTH_SHORT).show() }
            }
        }
        stageActions.addView(stageCopy, LinearLayout.LayoutParams(0,dp(38),1f))
        stageActions.addView(stageMark, LinearLayout.LayoutParams(0,dp(38),1f))
        scrollContent.addView(stageActions)
        scroll.addView(scrollContent)
        body!!.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val resizeRow = LinearLayout(this).apply { gravity = Gravity.END }
        val resize = TextView(this).apply {
            text = "◢  调整大小"
            textSize = 11f; setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(12), dp(8), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(0x553F82D7); cornerRadius = dp(8).toFloat()
            }
        }
        resizeRow.addView(resize)
        body!!.addView(resizeRow)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        attachResize(resize, screenWidth, screenHeight, density)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val initialWidth = (screenWidth * 0.72f).toInt().coerceAtMost(screenWidth - dp(16))
        val initialHeight = dp(200).coerceAtMost((screenHeight * 0.36f).toInt())
        expandedHeight = initialHeight
        val lp = WindowManager.LayoutParams(
            initialWidth, initialHeight, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                // Keep the coach's own pixels out of MediaProjection screenshots.
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0; y = dp(24)
        }
        params = lp
        panel = root
        try {
            windowManager?.addView(root, lp)
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit().putString("overlay_state", "running").apply()
        } catch (error: Exception) {
            Log.e("GrokSocial", "Unable to attach overlay window", error)
            panel = null
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
                .putString("overlay_state", "error: ${error.javaClass.simpleName}: ${error.message}").apply()
            stopSelf(); return
        }
        handler.post(refresh)
    }

    private fun attachDrag(handle: View) {
        handle.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val lp = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startX = lp.x; startY = lp.y; return true }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = startX + (event.rawX - downX).toInt()
                        lp.y = (startY + (event.rawY - downY).toInt()).coerceAtLeast(0)
                        runCatching { panel?.let { windowManager?.updateViewLayout(it, lp) } }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
    }

    private fun attachResize(handle: View, screenWidth: Int, screenHeight: Int, density: Float) {
        handle.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f; var downY = 0f; var startW = 0; var startH = 0
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val lp = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startW = lp.width; startH = lp.height; return true }
                    MotionEvent.ACTION_MOVE -> {
                        val minW = (220 * density).toInt()
                        val minH = (112 * density).toInt()
                        lp.width = (startW + (event.rawX - downX).toInt()).coerceIn(minW, screenWidth - (16 * density).toInt())
                        lp.height = (startH + (event.rawY - downY).toInt()).coerceIn(minH, (screenHeight * 0.72f).toInt())
                        runCatching { panel?.let { windowManager?.updateViewLayout(it, lp) } }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
    }

    private fun setCollapsed(value: Boolean) {
        collapsed = value
        body?.visibility = if (value) View.GONE else View.VISIBLE
        panel?.let { view ->
            params?.let { lp ->
                if (value) {
                    expandedHeight = lp.height
                    lp.height = (48 * resources.displayMetrics.density).toInt()
                } else {
                    lp.height = expandedHeight.coerceAtLeast((112 * resources.displayMetrics.density).toInt())
                }
                runCatching { windowManager?.updateViewLayout(view, lp) }
            }
        }
        collapseButtonView?.text = if (value) "展开" else "收起"
        collapseButtonView?.setOnClickListener { setCollapsed(!collapsed) }
    }

    private fun renderSuggestions(raw: String, inputFocused: Boolean, titleText: String) {
        val container = suggestions ?: return
        container.removeAllViews()
        val density = resources.displayMetrics.density
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }.take(8)
        if (lines.isEmpty()) return
        val title = TextView(this).apply {
            text = titleText; textSize = 11f; setTextColor(0xFFE6C98A.toInt())
            setPadding(0, (4 * density).toInt(), 0, (2 * density).toInt())
        }
        container.addView(title)
        lines.forEach { line ->
            val message = line.removePrefix("•").removePrefix("-").trim()
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val text = TextView(this).apply {
                this.text = message; textSize = 11f; setTextColor(0xFFFFFFFF.toInt())
                maxLines = 3; setPadding(0, (3 * density).toInt(), (4 * density).toInt(), (3 * density).toInt())
            }
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            val copy = Button(this).apply {
                this.text = "复制"; textSize = 10f; minWidth = (48 * density).toInt(); setPadding(0, 0, 0, 0)
                setOnClickListener { copyText(message) }
            }
            row.addView(copy)
            val fill = Button(this).apply {
                this.text = if (inputFocused) "填入" else "复制后粘贴"
                textSize = 10f; minWidth = (62 * density).toInt(); setPadding(0, 0, 0, 0)
                setOnClickListener {
                    val ok = ScreenReaderService.fillFocusedInput(this@OverlayService, message)
                    if (!ok) copyText(message)
                    else Toast.makeText(this@OverlayService, "已尝试填入输入框；请检查后自行发送", Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(fill)
            container.addView(row)
        }
    }

    private fun updateFillLabels(inputFocused: Boolean) {
        val container = suggestions ?: return
        for (i in 1 until container.childCount) {
            val row = container.getChildAt(i) as? LinearLayout ?: continue
            val fill = row.getChildAt(2) as? Button ?: continue
            fill.text = if (inputFocused) "填入" else "复制后粘贴"
        }
    }

    private fun copyText(value: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Grok Social 回复建议", value))
        Toast.makeText(this, "已复制，可以粘贴到聊天输入框", Toast.LENGTH_SHORT).show()
    }

    private fun startAsForegroundService() {
        val channelId = "grok_social_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channelId, "悬浮聊天助手", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Grok Social 正在运行")
            .setContentText("可调整大小的聊天建议面板已开启")
            .setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1108, notification,
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1108, notification)
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        panel?.let { view -> runCatching { windowManager?.removeView(view) } }
        panel = null; content = null; body = null; suggestions = null; screenRecognitionButton = null; mascot = null; collapseButtonView = null; params = null; windowManager = null
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("overlay_state", "stopped").apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
