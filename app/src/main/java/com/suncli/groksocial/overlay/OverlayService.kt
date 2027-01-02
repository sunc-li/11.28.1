package com.suncli.groksocial.overlay
import com.suncli.groksocial.v2.*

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
import com.suncli.groksocial.accessibility.ChatFrame
import com.suncli.groksocial.accessibility.CaptureTrace
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.accessibility.ScreenCaptureGate
import com.suncli.groksocial.ai.ChatHistoryStore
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
    private var expandedWidth = 0
    private var expandedX = 0
    private var expandedY = 0
    private var expandedHeader: LinearLayout? = null
    private var collapsedCloud: CloudMascotView? = null
    private var captureToggle: Button? = null
    private var historyToggle: Button? = null
    private var resumeButton: Button? = null
    private var lastCompletedAnalysis = 0L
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
    private var bindButton: Button? = null
    private var notice: TextView?=null
    private fun dialog(title:String,items:List<String>,action:(Int)->Unit){
        val d=AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()){_,i->action(i)}.setNegativeButton("取消",null).create()
        d.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        runCatching{d.show()}
    }
    private fun bindCurrent(){
        val p=livePrefs()
        val name=p.getString("contact_display_name","").orEmpty()
        val pkg=p.getString("source_package","").orEmpty()
        val epoch=Cards.epoch
        val matches=Cards.all(this).filter{it.optString("name")==name && it.optString("platform")==pkg}
        val list=matches.map{it.optString("alias").ifBlank{"无备注"}+" · "+it.optString("id").take(5)}
        dialog("当前：${name.ifBlank{"未确认"}}",list+listOf("临时会话 · 不绑定","新建独立资料卡","管理资料 / 粘贴 / 练习","本次建议有帮助","复制无原文诊断报告","立即重新识别","用资料卡生成开场","核对语音转写并练习","核对图片线索并练习")) { i->
            if(epoch!=Cards.epoch)return@dialog
            when(i-list.size){
                1,2->{
                    setCollapsed(true)
                    startActivity(Intent(this,StudioActivity::class.java).putExtra("new",i==list.size+1)
                        .putExtra("name",name).putExtra("platform",pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                3->if(Cards.bound.isBlank())Toast.makeText(this,"先绑定资料卡",Toast.LENGTH_SHORT).show() else {
                    Cards.feedback(this,"有帮助",p.getString("latest_analysis","").orEmpty());Toast.makeText(this,"已记入复盘",Toast.LENGTH_SHORT).show()
                }
                4->(getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("诊断",Cards.diagnostic(this)))
                5->{ScreenReaderService.requestCapture();ScreenReaderService.requestReanalysis()}
                7,8->{
                    val key=if(i-list.size==7)"latest_playback_text" else "latest_visual_evidence"
                    val evidence=p.getString(key,"").orEmpty()
                    if(!ScreenCaptureGate.allowsAnalysis() || evidence.isBlank()){
                        Toast.makeText(this,"当前没有可核对的内容",Toast.LENGTH_SHORT).show()
                        return@dialog
                    }
                    dialog("仅当内容和归属正确时使用",listOf("确认为对方内容，离线练习\n"+evidence.take(120))){
                        if(epoch==Cards.epoch && ScreenCaptureGate.allowsAnalysis() && evidence==p.getString(key,"")){
                            setCollapsed(true)
                            startActivity(Intent(this,StudioActivity::class.java).putExtra("single",evidence)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
                6->{
                    val a=Cards.current(this)
                    val topic=a.optString("interests").split("，",",","、","\n").first().trim().take(24)
                    val v=if(topic.isBlank()) "今天有没有哪件小事让你心情特别好？" else "突然好奇，你是怎么喜欢上${topic}的？"
                    dialog("点一下复制开场",listOf(v)){if(Cards.epoch==epoch)copyText(v)}
                }
                else->{
                    if(name.isBlank()||Cards.session.isBlank()||!ScreenCaptureGate.allowsAnalysis())return@dialog
                    Cards.bind(matches.getOrNull(i)?.optString("id").orEmpty())
                    p.edit().putString("latest_analysis","").putString("idle_openers","").apply()
                    ScreenReaderService.requestReanalysis()
                }
            }
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            val prefs = livePrefs()
            val analysis = if (ScreenCaptureGate.allowsAnalysis()) prefs.getString("latest_analysis", "").orEmpty() else ""
            val idle = if (ScreenCaptureGate.allowsAnalysis()) prefs.getString("idle_openers", "").orEmpty() else ""
            val mode = prefs.getString("suggestion_mode", "reply").orEmpty()
            val inputFocused = prefs.getBoolean("input_focused", false)
            val recognitionOn = prefs.getBoolean("manual_screen_recognition", false)
            val reauthorizeOcr = prefs.getBoolean("ocr_reauthorization_needed", false)
            captureToggle?.text = if (ScreenCaptureGate.enabled) "关闭聊天识别" else "开启聊天识别"
            val scanning = ChatHistoryStore.active() != null
            historyToggle?.text = if (scanning) "停止历史整理" else "开始历史整理"
            resumeButton?.visibility = if (ScreenCaptureGate.historyPaused && !scanning) View.VISIBLE else View.GONE
            screenRecognitionButton?.text = when {
                recognitionOn -> "关闭截图识别"
                reauthorizeOcr -> "重新授权截图"
                else -> "开启截图识别"
            }

            val detectedContact = prefs.getString("contact_display_name", "").orEmpty()
            val a=Cards.current(this@OverlayService)
            bindButton?.text=if(Cards.bound.isBlank())"绑定 / 更多" else "已绑 · "+a.optString("alias").ifBlank{a.optString("name")}.take(4)
            val relationship = RelationshipProfile.loadForContact(this@OverlayService, Cards.bound).copy(relationStage=Guidance.stages[a.optInt("stage")])
            val visibleContact = detectedContact.ifBlank { "正在识别…" }
            val captureState = if (!ScreenReaderService.isConnected()) "无障碍服务未连接；请在系统设置重新启用 Grok Social 无障碍服务" else prefs.getString("capture_state", "等待读取当前聊天窗口").orEmpty()
            val accessibilityCount = prefs.getInt("accessibility_message_candidates", 0)
            val ocrCount = prefs.getInt("ocr_message_candidates", 0)
            val ocrState = prefs.getString("ocr_state", "截图识别未启动").orEmpty()
            val preview = if (ScreenCaptureGate.allowsAnalysis() && ScreenReaderService.isConnected())
                prefs.getString("latest_text", "").orEmpty().lineSequence()
                    .filter { it.startsWith("对方：") || it.startsWith("我：") || it.startsWith("未知：") }
                    .toList().takeLast(2).joinToString("\n") { it.take(100) } else ""
            val profileHeader = (if (preview.isBlank()) "" else "$preview\n") + "当前聊天：$visibleContact\n人设：${relationship.personaName} · 关系阶段：${relationship.relationStage}\n识别状态：$captureState\n截图状态：$ocrState\n合并后 ${prefs.getInt("messageCount",0)} 条，待确认 ${prefs.getInt("unknownCount",0)} 条\n候选消息：无障碍 $accessibilityCount · OCR $ocrCount\n\n"
            val composeActive = prefs.getBoolean("compose_active", false)
            val analysisStartedAt = prefs.getLong("analysis_started_at", 0L)
            val analysisAge = if (analysisStartedAt > 0L) System.currentTimeMillis() - analysisStartedAt else 0L
            val state = prefs.getString("analysis_state", AnalysisState.IDLE)
            val actualAnalysis = analysisStartedAt > 0L && analysisAge in 0L..60_000L &&
                (state == AnalysisState.LOCAL_RUNNING || state == AnalysisState.CLOUD_PENDING ||
                    (state == AnalysisState.LOCAL_READY && LocalModelRuntime.state.value.status == LocalModelRuntime.Status.GENERATING))
            mascot?.thinking = actualAnalysis && ScreenCaptureGate.allowsAnalysis()
            collapsedCloud?.thinking = actualAnalysis && ScreenCaptureGate.allowsAnalysis()
            mascot?.organizing = scanning
            collapsedCloud?.organizing = scanning
            val completedAt = prefs.getLong("analysis_at", 0L)
            if (actualAnalysis.not() && ScreenCaptureGate.enabled && completedAt > lastCompletedAnalysis && lastCompletedAnalysis > 0L) {
                mascot?.celebrate(); collapsedCloud?.celebrate()
            }
            if (completedAt > lastCompletedAnalysis) lastCompletedAnalysis = completedAt
            val text = when {
                scanning -> "历史整理中：${prefs.getInt("history_count", 0)} 条可见消息；请从上往下慢慢翻。不会分析或上传过去的消息。"
                ScreenCaptureGate.historyPaused -> "历史整理已暂停。回到聊天最新消息后，再点恢复实时建议。"
                !ScreenCaptureGate.enabled -> "小云等待你的指示。不开启聊天识别也可以和小云文字或语音聊天。"
                !ScreenCaptureGate.canRead() -> "小云已收起，暂不读取屏幕。"
                analysis.isNotBlank() -> analysis
                !prefs.getString("latest_text", null).isNullOrBlank() && !composeActive ->
                    "已读取到聊天内容，正在本地分析；云端增强仅在输入框和键盘就绪时触发。"
                !prefs.getString("latest_text", null).isNullOrBlank() && analysisAge > 30_000L ->
                    "分析超过30秒仍未完成。请检查网络、DeepSeek API Key 和输入框权限，然后重新触发分析。"
                !prefs.getString("latest_text", null).isNullOrBlank() ->
                    "已读取到聊天内容，正在生成建议…"
                else -> "暂时没有读取到聊天文字。可点「读相册截图」，独立识别一张已保存的聊天截图。"
            }
            val visuals = if (ScreenCaptureGate.allowsAnalysis()) prefs.getString("latest_visual_evidence","").orEmpty() else ""
            val playback = if (ScreenCaptureGate.allowsAnalysis()) prefs.getString("latest_playback_text","").orEmpty() else ""
            val playbackState = if (ScreenCaptureGate.enabled) prefs.getString("playback_state","").orEmpty() else ""
            content?.text = (profileHeader + text + (if (visuals.isNotBlank()) "\n\n" + visuals else "") + (if (playbackState.isNotBlank()) "\n播放语音：" + playbackState else "") + (if (playback.isNotBlank()) "\n转写（归属未确认）：" + playback else "")).take(3800)
            val chat = prefs.getString("latest_text", "").orEmpty()
            val roadmap = RelationshipRoadmap.evaluate(relationship.relationStage, chat)
            val marks = RelationshipProgressStore.load(this@OverlayService, Cards.bound)
            val plan = RelationshipTree.plan(roadmap.phase, chat, marks)
            val latestIncoming = chat.lineSequence().lastOrNull { it.startsWith("对方：") || it.startsWith("我：") || it.startsWith("未知：") }.orEmpty()
            stageCandidate = if (ScreenCaptureGate.allowsAnalysis() && Cards.bound.isNotBlank() && !analysis.contains("风险提醒") && !analysis.contains("停止联系") && !a.optBoolean("paused") && latestIncoming.startsWith("对方：")) plan.nextTopic else null
            stageContact = Cards.bound
            stageTopicText?.text = if (detectedContact.isBlank()) "关系阶段：联系人未确认"
                else "关系阶段：${roadmap.step.label} · 讨论进度 ${plan.confirmedCount}/${plan.totalCount}\n" +
                    (stageCandidate?.let { "阶段话题：${it.title}\n要了解：${it.question}\n表达参考：${it.reply}\n下一步：${it.next}" }
                        ?: roadmap.evidence)
            stageCopy?.isEnabled = stageCandidate != null
            stageMark?.isEnabled = stageCandidate != null

            val source = if (mode == "idle" && extractSuggestionLines(idle).isNotEmpty()) idle else analysis
            val compact=Cards.db(this@OverlayService).getBoolean("compact",false)
            val suggestionLines = extractSuggestionLines(source).filter{Guidance.safe(it)}.take(if(compact)1 else 3)
            val warn=source.lineSequence().firstOrNull{it.startsWith("风险提醒：")}.orEmpty()
            notice?.text=listOf(warn,if(preview.isBlank())"" else visibleContact+" · "+preview.substringAfterLast('\n').take(60)).filter{it.isNotBlank()}.joinToString("\n")
            notice?.visibility=if(notice?.text.isNullOrBlank())View.GONE else View.VISIBLE
            notice?.setTextColor(if(warn.isBlank())0xffcdeee3.toInt() else 0xffffcf83.toInt())
            content?.visibility=if(compact && suggestionLines.isNotEmpty()) View.GONE else View.VISIBLE
            val title = if (mode == "idle" && source == idle && idle.isNotBlank()) {
                "对方超过10秒未发新消息 · 自然延续话题"
            } else {
                "针对对方最新消息 · 回复建议"
            }
            val suggestionText = suggestionLines.joinToString("\n")
            val renderKey=Cards.epoch.toString()+chat+suggestionText+title+analysis
            if (renderKey != lastRenderedSuggestions) {
                lastRenderedSuggestions = renderKey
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
        expandedHeader = header
        val title = TextView(this).apply {
            text = "恋语"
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
                if (!ScreenCaptureGate.allowsAnalysis()) return@setOnClickListener
                val prefs = livePrefs()
                val originalChat = prefs.getString("latest_text", "").orEmpty()
                val originalEpoch = Cards.epoch
                val latestLine = originalChat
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
                    val pkg = prefs.getString("source_package","").orEmpty()
                    val contact = prefs.getString("contact_display_name","").orEmpty()
                    val key = com.suncli.groksocial.accessibility.MessageAttribution.correctionKey(pkg, Cards.bound.ifBlank{contact}, message)
                    val dialog = AlertDialog.Builder(this@OverlayService)
                        .setTitle("这条消息是谁发送的？")
                        .setItems(arrayOf("对方发送", "我发送", "无法确定")) { _, which ->
                            val value = when (which) {
                                0 -> "OTHER"
                                1 -> "ME"
                                else -> "UNKNOWN"
                            }
                            if (!ScreenReaderService.verify(originalChat, originalEpoch) || contact != prefs.getString("contact_display_name","") || pkg != prefs.getString("source_package","") ||
                                !ScreenCaptureGate.allowsAnalysis()) return@setItems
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
            text = if (livePrefs()
                    .getBoolean("manual_screen_recognition", false)) "关闭截图识别" else "开启截图识别"
            textSize = 10f; minWidth = dp(70); setPadding(0, 0, 0, 0)
            setOnClickListener {
                val prefs = livePrefs()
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
        collapsedCloud = CloudMascotView(this).apply {
            contentDescription = "展开小云军师"; isClickable = true; visibility = View.GONE
            setOnClickListener { setCollapsed(false) }
        }
        root.addView(collapsedCloud, LinearLayout.LayoutParams(-1, -1))
        val voiceCoach = Button(this).apply {
            text = "语音问军师"
            textSize = 12f
            setOnClickListener {
                val prefs = livePrefs()
                val launch = Intent(this@OverlayService, com.suncli.groksocial.RelationshipCoachActivity::class.java)
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_CURRENT_CHAT, true)
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_CONTACT,
                        Cards.bound)
                    .putExtra(com.suncli.groksocial.RelationshipCoachActivity.EXTRA_SNAPSHOT,
                        prefs.getString("latest_text", "").orEmpty().take(12000))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            }
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val liveActions=LinearLayout(this)
        liveActions.addView(voiceCoach,LinearLayout.LayoutParams(0,dp(38),1f))
        val once=Button(this).apply{
            text="确认聊天区";textSize=12f;setPadding(0,0,0,0)
            setOnClickListener{
                val service=this@OverlayService
                fun note(s:String)=Toast.makeText(service,s,Toast.LENGTH_LONG).show()
                val original=ScreenReaderService.frameTarget()
                if(original==null){
                    note("需要开启聊天与截图识别，在全屏聊天窗口操作。前台不明确时不读取。")
                    return@setOnClickListener
                }
                val areas=ChatFrame.Area.values()
                val prompt=AlertDialog.Builder(service)
                    .setTitle("仅此会话一次 · "+original.pkg)
                    .setItems(arrayOf("我确认是聊天页 · 标题与双侧气泡核验","我确认中部 23%–69% 是聊天区","我确认下部 39%–78% 是聊天区","单次读屏 · 核验后选择一句")){_,i->
                        if(panel==null || !ScreenCaptureGate.allowsAnalysis())return@setItems
                        handler.postDelayed({
                            if(panel==null)return@postDelayed
                            val current=ScreenReaderService.frameTarget()
                            if(original!=current) {
                                panel?.visibility=View.VISIBLE
                                CaptureTrace.frame="changed-before"
                                note("当前窗口已变化或无法核验，请停留在同一聊天页再试")
                                return@postDelayed
                            }
                            val view=panel ?: return@postDelayed
                            val normal=params ?: return@postDelayed
                            val wm=windowManager ?: return@postDelayed
                            // INVISIBLE can leave a large rootless accessibility window. Collapse
                            // our own secure surface instead; unknown panels still block the read.
                            val tiny=WindowManager.LayoutParams().apply {
                                copyFrom(normal)
                                width=1
                                height=1
                                flags=flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            }
                            OneShot.request(original,areas.getOrElse(i){ChatFrame.Area.AUTO}){ result->
                                if(panel!==view)return@request
                                if(runCatching{wm.updateViewLayout(view,normal)}.isFailure){
                                    note("悬浮窗已失效，请重新打开")
                                    return@request
                                }
                                if(result.rows.isEmpty()){
                                    note(when(result.reason){
                                        "no-title"->"未找到标题。确认是聊天后可手选中部或下部区域。"
                                        "search-or-sensitive"->"疑似搜索、通讯录或敏感页面，不读取。"
                                        "timeout","blank"->"没有可读截图，请检查整屏授权。受保护页面无法读取。"
                                        "changed","changed-or-size"->"窗口或内容已变化，请停留在原聊天并重新确认。"
                                        else->"无法核实聊天气泡，请显示双方消息，收起键盘重试。"
                                    })
                                } else if(ScreenReaderService.frameTarget()==original){
                                    if(i==3){
                                        val rows=result.rows.asReversed()
                                        dialog("选一句，确认对方发送后练习",rows){index->
                                            handler.postDelayed({
                                                if(ScreenReaderService.frameTarget()!=original)return@postDelayed
                                                setCollapsed(true)
                                                startActivity(Intent(service,StudioActivity::class.java)
                                                    .putExtra("single",rows[index].substringAfter("：").take(500))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            },300)
                                        }
                                        return@request
                                    }
                                    setCollapsed(true)
                                    startActivity(Intent(service,com.suncli.groksocial.AgentActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                                        .putExtra("snapshot",result.rows.joinToString("\n").takeLast(3000))
                                        .putExtra("person","本次手动选择 · 逐条核对归属"))
                                }
                            }
                            // Hide after arming; this invalidation supplies a fresh frame even on a static page.
                            if(runCatching{wm.updateViewLayout(view,tiny)}.isFailure){
                                OneShot.stop()
                                note("无法收起悬浮窗，已取消读取")
                            }
                        },320L)
                    }.setNegativeButton("取消",null).create()
                prompt.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                prompt.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                runCatching{prompt.show()}.onFailure{note("无法显示确认框，请检查悬浮窗权限")}
            }
        }
        liveActions.addView(once,LinearLayout.LayoutParams(0,dp(38),1f))
        body!!.addView(liveActions)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chatButton = Button(this).apply {
            text = "智能体"; textSize = 10f
            setOnClickListener {
                val p = livePrefs()
                val chat = p.getString("latest_text","").orEmpty()
                val next = Intent(this@OverlayService, com.suncli.groksocial.AgentActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                if (ScreenCaptureGate.allowsAnalysis() && ScreenReaderService.verify(chat, Cards.epoch)) {
                    next.putExtra("snapshot",chat.takeLast(3000))
                    next.putExtra("person",p.getString("contact_display_name","").orEmpty().take(80))
                    // Legacy playback has no stored contact/snapshot ID. Keep it in the original overlay only.
                }
                setCollapsed(true)
                startActivity(next)
            }
        }
        captureToggle = Button(this).apply {
            textSize = 10f; setPadding(0,0,0,0); text = "开启聊天识别"
            setOnClickListener {
                val prefs = livePrefs()
                if (ScreenCaptureGate.enabled) {
                    ScreenCaptureGate.disable()
                    prefs.edit().putBoolean("manual_screen_recognition", false)
                        .putString("latest_text", "").putString("latest_analysis", "").putString("idle_openers", "")
                        .putString("latest_ocr_text", "").putString("ocr_state","聊天识别已关闭")
                        .putBoolean("compose_active", false).apply()
                    stopService(Intent(this@OverlayService, com.suncli.groksocial.capture.ScreenOcrService::class.java))
                } else ScreenCaptureGate.enable()
                ScreenReaderService.requestCapture()
            }
        }
        controls.addView(Button(this).apply {
            text = "读相册截图"; textSize = 10f; setPadding(0,0,0,0)
            setOnClickListener {
                setCollapsed(true)
                startActivity(Intent(this@OverlayService, com.suncli.groksocial.ChatImageActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        controls.addView(chatButton, LinearLayout.LayoutParams(0, dp(36), 1f))
        controls.addView(captureToggle, LinearLayout.LayoutParams(0, dp(36), 1f))
        body!!.addView(controls)
        historyToggle = Button(this).apply {
            text = "开始历史整理"; textSize = 10f
            setOnClickListener {
                val p = livePrefs()
                if (ChatHistoryStore.active() != null) {
                    ChatHistoryStore.stop()
                    ScreenReaderService.requestCapture()
                    return@setOnClickListener
                }
                val source = p.getString("source_package","").orEmpty()
                val contact = Cards.bound
                if (!ScreenCaptureGate.enabled || source.isBlank() || contact.isBlank() || (p.getInt("accessibility_message_candidates",0) <= 0 && p.getInt("ocr_message_candidates",0) <= 0)) {
                    Toast.makeText(this@OverlayService, "先开启识别并点「绑定」选择资料卡", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val scope = ChatHistoryStore.Scope(source,contact)
                if (ChatHistoryStore.start(scope)) {
                    ScreenCaptureGate.pauseForHistory()
                    p.edit().putString("latest_analysis","").putString("idle_openers","").putInt("history_count",ChatHistoryStore.load(this@OverlayService,scope).size).putBoolean("compose_active",false).apply()
                    ScreenReaderService.requestCapture()
                    Toast.makeText(this@OverlayService, "仅整理此联系人可见消息，请从旧到新翻阅", Toast.LENGTH_LONG).show()
                }
            }
        }
        resumeButton = Button(this).apply {
            text = "回到最新消息后恢复"; textSize = 10f; visibility = View.GONE
            setOnClickListener { ScreenCaptureGate.resumeLive(); ScreenReaderService.requestCapture() }
        }
        val quick=LinearLayout(this)
        bindButton=Button(this).apply {text="绑定 / 更多";textSize=11f;setPadding(0,0,0,0);setOnClickListener{bindCurrent()}}
        val tone=Button(this).apply{
            textSize=11f;setPadding(0,0,0,0)
            text=Guidance.levels[Cards.db(this@OverlayService).getInt("scale",1)]
            setOnClickListener{
                dialog("切换表达尺度",Guidance.levels){i->
                    Cards.db(this@OverlayService).edit().putInt("scale",i).apply()
                    text=Guidance.levels[i]
                    livePrefs().edit().putString("latest_analysis","").putString("idle_openers","").apply()
                    ScreenReaderService.requestReanalysis()
                }
            }
        }
        historyToggle?.setPadding(0,0,0,0)
        listOf(bindButton,tone,historyToggle).forEach{quick.addView(it,LinearLayout.LayoutParams(0,dp(36),1f))}
        body!!.addView(quick)
        body!!.addView(resumeButton, LinearLayout.LayoutParams(-1,dp(32)))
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
        
        suggestions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        notice=TextView(this).apply{textSize=13f;setPadding(dp(5),dp(4),dp(5),dp(4))}
        scrollContent.addView(notice)
        scrollContent.addView(suggestions)
        scrollContent.addView(content)
        stageTopicText = TextView(this).apply {
            text = "关系阶段：等待读取"; textSize = 11f; setTextColor(0xffdbeeff.toInt()); setPadding(dp(4),dp(5),dp(4),dp(4))
        }
        scrollContent.addView(stageTopicText)
        val stageActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stageCopy = Button(this).apply {
            text = "复制阶段话题"; textSize = 10f; isEnabled = false
            setOnClickListener {
                val branch = stageCandidate ?: return@setOnClickListener
                val current = Cards.bound
                if (current != stageContact || stageContact.isBlank()) return@setOnClickListener
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("阶段话题", branch.reply))
                Toast.makeText(this@OverlayService, "已复制参考表达，按真实情况发送", Toast.LENGTH_SHORT).show()
            }
        }
        stageMark = Button(this).apply {
            text = "标记已聊清"; textSize = 10f; isEnabled = false
            setOnClickListener {
                val branch = stageCandidate ?: return@setOnClickListener
                val current = Cards.bound
                if (current != stageContact || stageContact.isBlank()) return@setOnClickListener
                runCatching { RelationshipProgressStore.mark(this@OverlayService, stageContact, branch.id, true) }
                    .onSuccess { Toast.makeText(this@OverlayService, "已记录讨论进度；未确认关系", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this@OverlayService, "记录失败，请重试", Toast.LENGTH_SHORT).show() }
            }
        }
        stageActions.addView(stageCopy, LinearLayout.LayoutParams(0,dp(38),1f))
        stageActions.addView(stageMark, LinearLayout.LayoutParams(0,dp(38),1f))
        scrollContent.addView(stageActions)
        val media = Button(this).apply {
            text = "分析图片 / 语音文件"; textSize = 10f
            setOnClickListener { startActivity(Intent(this@OverlayService,com.suncli.groksocial.MediaInsightActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        scrollContent.addView(media,LinearLayout.LayoutParams(-1,dp(36)))
        val audioActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val playbackStart = Button(this).apply {
            text = "转写播放语音"; textSize = 10f
            setOnClickListener {
                val p = livePrefs()
                if (!ScreenCaptureGate.allowsAnalysis() || !p.getBoolean("manual_screen_recognition",false)) {
                    Toast.makeText(this@OverlayService,"请先开启聊天与截图识别",Toast.LENGTH_SHORT).show();return@setOnClickListener
                }
                if (androidx.core.content.ContextCompat.checkSelfPermission(this@OverlayService,android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this@OverlayService,"需先在系统应用权限中允许录音，播放转写不会使用麦克风",Toast.LENGTH_LONG).show();return@setOnClickListener
                }
                startService(Intent(this@OverlayService,com.suncli.groksocial.capture.ScreenOcrService::class.java).apply { action = com.suncli.groksocial.capture.ScreenOcrService.ACTION_PLAYBACK_START })
            }
        }
        val playbackStop = Button(this).apply {
            text = "停止转写"; textSize = 10f
            setOnClickListener {
                if (livePrefs().getBoolean("manual_screen_recognition",false))
                    startService(Intent(this@OverlayService,com.suncli.groksocial.capture.ScreenOcrService::class.java).apply { action = com.suncli.groksocial.capture.ScreenOcrService.ACTION_PLAYBACK_STOP })
            }
        }
        audioActions.addView(playbackStart,LinearLayout.LayoutParams(0,dp(37),1f));audioActions.addView(playbackStop,LinearLayout.LayoutParams(0,dp(37),1f))
        scrollContent.addView(audioActions)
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
        val layoutPrefs=Cards.db(this)
        val initialWidth = layoutPrefs.getInt("width",(screenWidth * 0.88f).toInt()).coerceIn(minOf(dp(240),screenWidth-dp(16)),screenWidth-dp(16))
        val initialHeight = layoutPrefs.getInt("height",dp(440).coerceAtMost((screenHeight*0.55f).toInt())).coerceIn(minOf(dp(310),screenHeight*3/4),screenHeight*3/4)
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
            x = layoutPrefs.getInt("x",0).coerceIn(-(screenWidth-initialWidth)/2,(screenWidth-initialWidth)/2); y = layoutPrefs.getInt("y",dp(24)).coerceIn(0,screenHeight-initialHeight)
        }
        params = lp
        panel = root
        try {
            windowManager?.addView(root, lp)
            root.post { if(panel===root) CaptureTrace.panelId=runCatching{root.createAccessibilityNodeInfo().windowId}.getOrDefault(-1) }
            livePrefs().edit().putString("overlay_state", "running").apply()
            // An explicit projection grant may precede overlay creation.
            if (ScreenCaptureGate.enabled) {
                ScreenCaptureGate.setExpanded(true)
                ScreenReaderService.requestCapture()
            } else setCollapsed(true)
        } catch (error: Exception) {
            Log.e("GrokSocial", "Unable to attach overlay window", error)
            panel = null
            livePrefs().edit()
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
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if(!collapsed) Cards.db(this@OverlayService).edit().putInt("x",lp.x).putInt("y",lp.y).putInt("width",lp.width).putInt("height",lp.height).apply()
                        return true
                    }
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
                        val minW = minOf((240 * density).toInt(),screenWidth-(16*density).toInt())
                        val minH = minOf((310 * density).toInt(),(screenHeight*0.72f).toInt())
                        lp.width = (startW + (event.rawX - downX).toInt()).coerceIn(minW, screenWidth - (16 * density).toInt())
                        lp.height = (startH + (event.rawY - downY).toInt()).coerceIn(minH, (screenHeight * 0.72f).toInt())
                        runCatching { panel?.let { windowManager?.updateViewLayout(it, lp) } }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if(!collapsed) Cards.db(this@OverlayService).edit().putInt("x",lp.x).putInt("y",lp.y).putInt("width",lp.width).putInt("height",lp.height).apply()
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun setCollapsed(value: Boolean) {
        if (collapsed == value) return
        collapsed = value
        ScreenCaptureGate.setExpanded(!value)
        body?.visibility = if (value) View.GONE else View.VISIBLE
        expandedHeader?.visibility = if (value) View.GONE else View.VISIBLE
        collapsedCloud?.visibility = if (value) View.VISIBLE else View.GONE
        panel?.let { view ->
            params?.let { lp ->
                val density = resources.displayMetrics.density
                val size = (56 * density).toInt()
                if (value) {
                    expandedWidth = lp.width; expandedHeight = lp.height; expandedX = lp.x; expandedY = lp.y
                    view.setPadding(0,0,0,0); view.background = null
                    lp.width = size; lp.height = size
                    lp.gravity = Gravity.TOP or Gravity.RIGHT
                    lp.x = (4*density).toInt(); lp.y = expandedY.coerceIn(0, (resources.displayMetrics.heightPixels-size).coerceAtLeast(0))
                } else {
                    lp.width = expandedWidth.coerceAtLeast((230*density).toInt())
                    lp.height = expandedHeight.coerceAtLeast((240*density).toInt())
                    lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    lp.x = expandedX; lp.y = expandedY.coerceAtLeast(0)
                    view.setPadding((10*density).toInt(),(6*density).toInt(),(10*density).toInt(),(7*density).toInt())
                    view.background = GradientDrawable().apply { setColor(0x99303038.toInt()); cornerRadius = 16*density; setStroke(density.toInt().coerceAtLeast(1), 0x77FFFFFF) }
                }
                runCatching { windowManager?.updateViewLayout(view, lp) }
            }
        }
        collapseButtonView?.text = "收起"
        collapseButtonView?.setOnClickListener { setCollapsed(true) }
        ScreenReaderService.requestCapture()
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
        val expected=livePrefs().getString("latest_text","").orEmpty()
        val epoch=Cards.epoch
        val why=livePrefs().getString("latest_analysis","").orEmpty().lineSequence().firstOrNull{it.startsWith("一句话拆解：")}?.substringAfter("：").orEmpty()
        fun valid():Boolean {
            if(ScreenReaderService.verify(expected,epoch))return true
            Toast.makeText(this,"会话已变化，请查看最新建议",Toast.LENGTH_SHORT).show()
            return false
        }
        lines.forEachIndexed { index,line ->
            val message = line.removePrefix("•").removePrefix("-").trim()
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val text = TextView(this).apply {
                this.text = message; textSize = if(index==0)16f else 13f;
                setOnClickListener{if(valid())copyText(message)}; setTextColor(0xFFFFFFFF.toInt())
                maxLines = 3; setPadding(0, (3 * density).toInt(), (4 * density).toInt(), (3 * density).toInt())
            }
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            val copy = Button(this).apply {
                this.text = "复制"; textSize = 10f; minWidth = (48 * density).toInt(); setPadding(0, 0, 0, 0)
                setOnClickListener { if(valid())copyText(message) }
            }
            row.addView(copy)
            val fill = Button(this).apply {
                this.text = if (inputFocused) "填入" else "复制后粘贴"
                textSize = 10f; minWidth = (62 * density).toInt(); setPadding(0, 0, 0, 0)
                setOnClickListener {
                    if(!valid())return@setOnClickListener
                    val ok = ScreenReaderService.fillFocusedInput(this@OverlayService, message)
                    if (!ok) copyText(message)
                    else Toast.makeText(this@OverlayService, "已尝试填入输入框；请检查后自行发送", Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(fill)
            container.addView(row)
            if(index==0 && why.isNotBlank()) container.addView(TextView(this).apply{this.text="为什么 · "+why.take(90);textSize=12f;setTextColor(0xffcce9df.toInt())})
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
        Cards.feedback(this,"复制",value)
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
        CaptureTrace.panelId=-1
        OneShot.stop()
        handler.removeCallbacks(refresh)
        ScreenCaptureGate.disable()
        stopService(Intent(this, com.suncli.groksocial.capture.ScreenOcrService::class.java))
        panel?.let { view -> runCatching { windowManager?.removeView(view) } }
        panel = null; content = null; body = null; suggestions = null; screenRecognitionButton = null; mascot = null; collapseButtonView = null; params = null; windowManager = null
        livePrefs().edit()
            .putString("overlay_state", "stopped").apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
