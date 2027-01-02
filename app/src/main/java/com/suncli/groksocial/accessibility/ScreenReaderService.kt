package com.suncli.groksocial.accessibility
import com.suncli.groksocial.v2.*

import android.accessibilityservice.AccessibilityService
import kotlinx.coroutines.flow.first
import android.app.KeyguardManager
import android.util.DisplayMetrics
import android.view.WindowManager
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.accessibility.AccessibilityNodeInfo
import com.suncli.groksocial.ai.DeepSeekClient
import android.util.Log
import android.provider.Settings
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.LocalModelRuntime
import com.suncli.groksocial.ai.ChatHistoryCore
import com.suncli.groksocial.ai.ChatHistoryStore
import com.suncli.groksocial.ai.HistoryMessage
import com.suncli.groksocial.ai.CoachReplyContract
import kotlinx.coroutines.withTimeoutOrNull
import com.suncli.groksocial.ai.RelationshipProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Reads text exposed by the active app's Accessibility tree.
 * Accessibility capture is independent from the optional MediaProjection OCR switch.
 */
class ScreenReaderService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var analysisJob: Job? = null
    private var idleJob: Job? = null
    private var emptyOcrScope: CaptureScope? = null
    private var emptyFrameScope: CaptureScope? = null
    private var emptyFrameAt = 0L
    private var lastSnapshot = ""
    private var lastSourcePackage = ""
    private var lastDraft = ""
    private var lastFocusState = false
    private var lastComposeActive = false
    private var lastIncomingMessage = ""
    private var analysisGeneration = 0
    private var idleGeneration = 0
    private var destroyed = false
    private var newestOcrFrame = -1L
    private var newestVisualFrame = -1L
    @Volatile private var ocrScope: CaptureScope? = null
    private var historyAccessibilityKnown = false
    @Volatile private var activeImageRegion: Rect? = null

    private data class ChatLine(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val attribution: MessageAttribution.Result,
        val visibleTime: String = ""
    )

    private data class UiState(
        val inputFocused: Boolean = false,
        val inputText: String = "",
        val keyboardVisible: Boolean = false,
        val imageDescriptions: List<String> = emptyList(),
        val composerTop: Int? = null,
        val imageRegion: Rect? = null
    )

    private val pollWindow = object : Runnable {
        override fun run() {
            if (destroyed) return
            safeCaptureActiveWindow()
            mainHandler.postDelayed(this, 2_000L)
        }
    }

    private val idleCheck = object : Runnable {
        override fun run() {
            if (destroyed) return
            val prefs = livePrefs()
            val incoming = prefs.getString("last_incoming_message", "").orEmpty()
            val incomingAt = prefs.getLong("last_incoming_at", 0L)
            if (incoming.isBlank() || incomingAt == 0L) return
            val elapsed = System.currentTimeMillis() - incomingAt
            if (elapsed < 10_000L) {
                mainHandler.postDelayed(this, 10_000L - elapsed)
                return
            }
            val state = inspectUi(foregroundChatRoot())
            if (!state.inputFocused || !state.keyboardVisible || !ScreenCaptureGate.allowsAnalysis()) return
            val alreadyShown = prefs.getString("idle_shown_for", "").orEmpty()
            if (alreadyShown == incoming) return
            val contextText = prefs.getString("latest_text", "").orEmpty()
            if (contextText.isBlank()) return
            prefs.edit().putString("idle_shown_for", incoming)
                .putString("suggestion_mode", "idle")
                .putString("idle_openers", "正在结合刚才的聊天内容生成自然的延续话题…").apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
            val generation = ++idleGeneration
            idleJob?.cancel()
            idleJob = serviceScope.launch {
                val safeResult = LocalAiEngine.suggestIdle(this@ScreenReaderService, contextText)
                if (generation != idleGeneration) return@launch
                prefs.edit().putString("idle_openers", safeResult)
                    .putLong("idle_openers_at", System.currentTimeMillis()).apply()
                sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        ocrScope = null
        destroyed = false
        livePrefs().edit()
            .putString("capture_state", "无障碍实时读取已连接；每2秒检查当前聊天窗口").apply()
        mainHandler.removeCallbacks(pollWindow)
        mainHandler.post(pollWindow)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if(event.packageName?.toString()!=packageName && (event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType==AccessibilityEvent.TYPE_VIEW_SCROLLED ||
            (event.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && event.windowId==front?.id))) revision++
        if(event.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED || event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){
            val prior=front
            if(ScreenCaptureGate.canRead())safeCaptureActiveWindow()
            if(prior!=null && (front?.id!=prior.id || front?.pkg!=prior.pkg))revision++
            return
        }
        if(event.eventType==AccessibilityEvent.TYPE_VIEW_SCROLLED && event.packageName?.toString()!=packageName && !ScreenCaptureGate.historyPaused && ScreenCaptureGate.allowsAnalysis() && event.fromIndex>=0 && event.toIndex>=0 && event.itemCount>0 && event.toIndex<event.itemCount-1 && event.packageName?.toString()==lastSourcePackage){
            ScreenCaptureGate.pauseForHistory()
            clearCapture(livePrefs(),"正在浏览旧消息，回到底部后点恢复")
            return
        }
        val sourcePackage = event.packageName?.toString().orEmpty()
        if (sourcePackage.isBlank() || sourcePackage == packageName ||
            sourcePackage.contains("inputmethod", true) ||
            sourcePackage.contains("keyboard", true) ||
            sourcePackage == "com.android.systemui") return
        safeCaptureActiveWindow(sourcePackage)
    }

    private fun safeCaptureActiveWindow(eventPackage: String = "") {
        try {
            captureActiveWindow(eventPackage)
        } catch (error: Exception) {
            Log.e("GrokSocial", "Accessibility capture failed: "+error.javaClass.simpleName)
            clearCapture(livePrefs(), "读取异常，已清除旧会话")
            livePrefs().edit()
                .putBoolean("compose_active", false)
                .putLong("compose_active_at", 0L)
                .putString("capture_state", "读取异常：${error.javaClass.simpleName}，请重新进入聊天页")
                .apply()
            sendBroadcast(Intent(ACTION_SCREEN_TEXT_UPDATED).setPackage(packageName))
        }
    }

    private fun clearCapture(prefs: android.content.SharedPreferences, reason: String) {
        Cards.switchTo("")
        prefs.edit().putInt("nodeCount",0).putInt("messageCount",0).putInt("unknownCount",0)
            .putString("analysis_state",AnalysisState.IDLE).putString("latest_playback_text","").apply()
        ChatHistoryStore.stop()
        ocrScope = null
        activeImageRegion = null
        lastSnapshot = ""
        lastDraft = ""
        lastFocusState = false
        lastComposeActive = false
        lastIncomingMessage = ""
        analysisGeneration++
        idleGeneration++
        analysisJob?.cancel()
        idleJob?.cancel()
        mainHandler.removeCallbacks(idleCheck)
        prefs.edit().putString("latest_text", "").putString("latest_analysis", "")
            .putString("latest_ocr_text", "").putString("contact_display_name", "")
            .putString("idle_openers", "").putString("image_openers", "").putString("latest_visual_evidence", "")
            .putString("last_incoming_message", "").putLong("last_incoming_at", 0L)
            .putString("idle_shown_for", "").putInt("ocr_message_candidates", 0)
            .putInt("accessibility_message_candidates", 0)
            .putBoolean("compose_active", false).putBoolean("input_focused", false)
            .putLong("compose_active_at", 0L).putString("capture_state", reason).apply()
    }

    private var revision=0L
    private var front:FrameTarget?=null

    /** Inspect window metadata first. Do not traverse another application's nodes. */
    private fun foregroundChatRoot(): AccessibilityNodeInfo? {
        front=null
        val active=runCatching { rootInActiveWindow }.getOrNull()
        val aw=active?.windowId
        val ap=active?.packageName?.toString().orEmpty()
        val metrics=realDisplayMetrics()
        val w=metrics.widthPixels
        val h=metrics.heightPixels
        val list=runCatching { windows.orEmpty() }.getOrDefault(emptyList())
            .filter { android.os.Build.VERSION.SDK_INT<30 || it.displayId==android.view.Display.DEFAULT_DISPLAY }
            .sortedByDescending{it.layer}
        fun bounds(win:AccessibilityWindowInfo)=Rect().also { win.getBoundsInScreen(it) }
        val apps=list.filter{it.type==AccessibilityWindowInfo.TYPE_APPLICATION &&
            !(CaptureTrace.panelId>=0 && it.id==CaptureTrace.panelId && !it.isFocused &&
                runCatching{it.root?.packageName?.toString()}.getOrNull()==packageName)}
        val top=apps.firstOrNull()
        val activeWindow=list.firstOrNull{it.id==aw}
        val ime=list.filter{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}
        val imeY=ime.map{bounds(it)}.filter{it.height()>0 && it.width()>0 && it.top in 1 until h}
            .minOfOrNull{it.top}
        CaptureTrace.keyboard=ime.isNotEmpty()
        if(livePrefs().getBoolean("keyboard_visible",false)!=ime.isNotEmpty())
            livePrefs().edit().putBoolean("keyboard_visible",ime.isNotEmpty()).apply()
        val rect=top?.let{bounds(it)} ?: Rect()
        val tr=runCatching {top?.root}.getOrNull()?.takeIf{it.windowId==top?.id}
        val tp=tr?.packageName?.toString().orEmpty()
        val owner=when {
            active==null -> ForegroundPolicy.Active.NONE
            top!=null && aw==top.id -> ForegroundPolicy.Active.SAME
            activeWindow?.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD -> ForegroundPolicy.Active.IME
            ap==packageName && (activeWindow?.type!=AccessibilityWindowInfo.TYPE_APPLICATION ||
                (aw==CaptureTrace.panelId && CaptureTrace.panelId>=0)) &&
                activeWindow?.isFocused!=true -> ForegroundPolicy.Active.OWN_OVERLAY
            ap=="com.android.systemui" && activeWindow?.type==AccessibilityWindowInfo.TYPE_SYSTEM &&
                !activeWindow.isFocused && bounds(activeWindow).height()<h/8 -> ForegroundPolicy.Active.SYSTEM_BAR
            else -> ForegroundPolicy.Active.CONFLICT
        }
        val blocked=list.takeWhile{it.id!=top?.id}.any { win ->
            val b=bounds(win)
            win.type!=AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                (win.isFocused || (b.height()>h/6 && b.width()>w/3 &&
                    runCatching{win.root?.packageName?.toString()}.getOrNull()!=packageName))
        }
        val bottom=minOf(rect.bottom,h,imeY ?: h)
        val fits=rect.left<=w/12 && rect.right>=w*11/12 && rect.top in 0..h/8 &&
            bottom-rect.top>=h/3 && top?.isInPictureInPictureMode!=true
        val conflict=owner==ForegroundPolicy.Active.SAME && tp.isNotBlank() && ap.isNotBlank() && tp!=ap
        val code=ForegroundPolicy.decide(ForegroundPolicy.Evidence(apps.size,fits,top?.isFocused==true,
            top?.isActive==true,owner,tp.isNotBlank(),ap.isNotBlank(),blocked,conflict))
        val root=when(code){"active"->active;"top"->tr;else->null}
        val pkg=root?.packageName?.toString().orEmpty()
        val kind=when{
            tp==packageName->"self"
            tp.isBlank()->"empty"
            ChatAppAdapter.resolve(tp)!=null->"adapter"
            else->"other"
        }
        val trace="A=$owner T=$kind F=${top?.isFocused==true} L=${top?.layer ?: -1} apps=${apps.size} ime=${ime.size} result=$code"
        CaptureTrace.record(trace,tp!=packageName && ap!=packageName || ChatAppAdapter.resolve(tp)!=null)
        if(top==null || root==null || !ForegroundPolicy.permitted(pkg,packageName,true))return null
        val b=Rect().also{root.getBoundsInScreen(it)}
        if(!Rect.intersects(b,rect)) {CaptureTrace.record("$trace root-invisible",true);return null}
        if(top.isFocused && (ime.isEmpty() || imeY!=null) && rect.left>=-w/30 && rect.right<=w+w/30)
            front=FrameTarget(pkg,top.id,w,h,bottom,revision)
        return root
    }

    private fun targetForFrame():FrameTarget? {
        if(destroyed || !ScreenCaptureGate.allowsAnalysis() ||
            !livePrefs().getBoolean("manual_screen_recognition",false) ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false ||
            getSystemService(android.os.PowerManager::class.java)?.isInteractive!=true)return null
        foregroundChatRoot() ?: return null
        val target=front ?: return null
        if(target.pkg=="com.tencent.mm" && CaptureTrace.page=="search-page")return null
        if(target.pkg==Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/'))return null
        if(target.pkg.startsWith("com.android.") || target.pkg.contains("launcher",true))return null
        return target
    }
    /** Polling is intentional: some chat apps update their tree without a useful event. */
    private fun captureActiveWindow(eventPackage: String = "") {
        val prefs = livePrefs()
        if (!ScreenCaptureGate.canRead()) {
            if (lastSnapshot.isNotBlank() || prefs.getString("latest_text", "").orEmpty().isNotBlank() || prefs.getString("capture_state", "") != "聊天识别已暂停；展开小云并主动开启")
                clearCapture(prefs, "聊天识别已暂停；展开小云并主动开启")
            return
        }
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            revision++;front=null;CaptureTrace.current="locked"
            clearCapture(prefs, "屏幕已锁定；解锁后自动恢复聊天文字读取")
            return
        }
        val root = foregroundChatRoot()
        if (root == null) {
            clearCapture(prefs, "前台证据不足，暂停识别 · ${CaptureTrace.current}")
            return
        }
        val sourcePackage = root.packageName?.toString().orEmpty()
        if (sourcePackage.isBlank() || sourcePackage == packageName ||
            sourcePackage.contains("inputmethod", true) ||
            sourcePackage.contains("keyboard", true) ||
            sourcePackage == "com.android.systemui") {
            clearCapture(prefs, "当前窗口不是聊天页面")
            return
        }

        // Only capture the explicitly supported chat apps. Do not collect unrelated screens.
        if (ChatAppAdapter.resolve(sourcePackage) == null) {
            CaptureTrace.page="manual-only"
            clearCapture(prefs,"其他应用 · 仅在当前会话点「确认聊天区」单次授权")
            return
        }
        if (sourcePackage != lastSourcePackage) {
            ChatHistoryStore.active()?.let { if (it.source != sourcePackage) ChatHistoryStore.stop() }
            ocrScope = null
            lastSourcePackage = sourcePackage
            lastSnapshot = ""
            lastDraft = ""
            lastFocusState = false
            lastIncomingMessage = ""
            prefs.edit()
                .putString("latest_text", "")
                .putString("latest_analysis", "")
                .putString("idle_openers", "")
                .putString("image_openers", "")
                .putString("contact_display_name", "")
                .putString("last_incoming_message", "")
                .putLong("last_incoming_at", 0L)
                .putString("idle_shown_for", "")
                .putString("source_package", sourcePackage)
                .putString("suggestion_mode", "reply")
                .putString("capture_state", "已切换聊天应用，正在读取当前窗口").apply()
            analysisGeneration++
            idleGeneration++
            analysisJob?.cancel()
            idleJob?.cancel()
            mainHandler.removeCallbacks(idleCheck)
        }

        val inspection=inspectWeChatWindow(root)
        CaptureTrace.page=inspection.decision.reason
        if(inspection.decision.reason=="search-page"){
            clearCapture(prefs,"搜索页面，不读取消息")
            return
        }
        val weChat = if (sourcePackage == "com.tencent.mm") inspection else null
        if (weChat != null) {
            prefs.edit().putString("wechat_window_state", weChat.diagnostics).apply()
            if (!weChat.decision.isConversation && !(weChat.ocrOnly && prefs.getBoolean("manual_screen_recognition",false) && ScreenCaptureGate.allowsAnalysis())) {
                clearCapture(prefs, "微信会话未确认，请点「确认聊天区」（${weChat.diagnostics}）")
                return
            }
        }

        val inspectedUi = inspectUi(root)
        val uiState = if (weChat != null) inspectedUi.copy(composerTop = weChat.composerTop) else inspectedUi
        val priorRegion=activeImageRegion
        activeImageRegion = uiState.imageRegion?.takeIf { region -> uiState.composerTop != null && region.bottom <= uiState.composerTop }?.let { Rect(it) }
        if (priorRegion!=activeImageRegion) {
            newestVisualFrame=android.os.SystemClock.elapsedRealtime()
            prefs.edit().putString("latest_visual_evidence","").apply()
        }
        val composeActive = weChat?.ocrOnly != true && isSupportedChatApp(sourcePackage) && uiState.inputFocused && uiState.keyboardVisible
        prefs.edit().putBoolean("input_focused", uiState.inputFocused)
            .putBoolean("keyboard_visible", uiState.keyboardVisible)
            .putBoolean("compose_active", composeActive)
            .putLong("compose_active_at", if (composeActive) System.currentTimeMillis() else 0L)
            .apply()
        if (!composeActive && lastComposeActive) {
            // Stop only cloud-authorized work. Keep the offline analysis visible and usable.
            // Do not cancel the local analysis job. It may still be preparing the
            // offline result; the cloud gate is checked after that result is published.
            idleGeneration++; idleJob?.cancel()
            mainHandler.removeCallbacks(idleCheck)
            prefs.edit().putString("idle_openers", "")
                .putString("analysis_state", AnalysisState.COMPLETE_LOCAL)
                .putString("capture_state", "聊天输入框/键盘未打开：本地分析继续，云端分析暂停").apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
        }
        if (uiState.inputText != lastDraft) {
            lastDraft = uiState.inputText
            if (lastDraft.isNotBlank()) {
                mainHandler.removeCallbacks(idleCheck)
                idleGeneration++
                idleJob?.cancel()
                prefs.edit().putString("idle_openers", "").apply()
            }
        }

        val (visibleLines, contactName) = collectChatLines(root, prefs, uiState.composerTop)
        val chatLines = if (weChat?.ocrOnly == true) emptyList() else visibleLines
        val historyScope = ChatHistoryStore.Scope(sourcePackage, Cards.bound)
        ChatHistoryStore.stopIfDifferent(historyScope)
        val identity = "$sourcePackage/${root.windowId}/$contactName"
        val oldScope = ocrScope
        if ((Cards.session.isNotBlank() && Cards.session != identity) || (oldScope != null && (oldScope.sourcePackage != sourcePackage ||
                oldScope.windowId != root.windowId || oldScope.contact != contactName))) {
            clearCapture(prefs, "已切换聊天会话")
            prefs.edit().putBoolean("compose_active", composeActive)
                .putBoolean("input_focused", uiState.inputFocused)
                .putLong("compose_active_at", if (composeActive) System.currentTimeMillis() else 0L).apply()
        }
        Cards.switchTo(identity)
        prefs.edit()
            .putInt("accessibility_message_candidates", chatLines.size)
            .putLong("accessibility_last_capture_at", System.currentTimeMillis())
            .apply()
        prefs.edit().putString("contact_display_name", contactName).putString("source_package",sourcePackage).apply()
        val transcript = chatLines.mapNotNull { line ->
            val normalized = normalizeChatText(line.text)
            if (normalized.isBlank()) null
            else "${line.attribution.sender.label}：$normalized"
        }.joinToString("\n")
        updateImageOpeners(transcript, uiState.imageDescriptions, prefs)

        val header = "[聊天应用包名] $sourcePackage\n" +
            (if (contactName.isNotBlank()) "[当前聊天对象] $contactName\n" else "")
        val snapshot = if (transcript.isBlank()) "" else header + CoachReplyContract.recentChat(transcript,8800)
        if (ScreenCaptureGate.historyPaused) {
            // Scrolling old messages must never drive live suggestions, cloud calls or one-tap replies.
            val historyOcrScope = if (ChatHistoryStore.active() == historyScope && contactName.isNotBlank() && uiState.composerTop != null)
                CaptureScope(sourcePackage, root.windowId, contactName, snapshot, uiState.composerTop) else null
            if (ocrScope != historyOcrScope) ocrScope = historyOcrScope
            analysisGeneration++; idleGeneration++
            analysisJob?.cancel(); idleJob?.cancel()
            mainHandler.removeCallbacks(idleCheck)
            historyAccessibilityKnown = chatLines.any { it.attribution.sender.label == "我" || it.attribution.sender.label == "对方" }
            val ocrEnabled = prefs.getBoolean("manual_screen_recognition", false)
            val count = if (ChatHistoryStore.active() == historyScope && contactName.isNotBlank() && uiState.composerTop != null &&
                (historyAccessibilityKnown || !ocrEnabled)) {
                val now = System.currentTimeMillis()
                ChatHistoryStore.record(this, historyScope, chatLines.map {
                    HistoryMessage(it.attribution.sender.label, normalizeChatText(it.text), it.visibleTime, now)
                })
            } else 0
            lastSnapshot = ""
            prefs.edit().putString("latest_text", "").putString("latest_analysis", "")
                .putString("latest_ocr_text", "").putString("idle_openers", "")
                .putBoolean("compose_active", false).putBoolean("input_focused", false)
                .putString("analysis_state", AnalysisState.IDLE)
                .putInt("history_count", if (count > 0) count else prefs.getInt("history_count", 0))
                .putString("capture_state", if (ChatHistoryStore.active() != null) "正在整理可见历史；实时建议暂停" else "历史整理已停止；回到最新消息后手动恢复")
                .apply()
            return
        }
        val scope = if (contactName.isNotBlank() && uiState.composerTop != null)
            CaptureScope(sourcePackage, root.windowId, contactName, snapshot, uiState.composerTop, chatLines.maxOfOrNull { it.bottom } ?: 0)
            else null
        // Only debounce empty nodes in the very same verified chat. Never carry a snapshot across a switch.
        if (snapshot.isBlank() && scope != null && oldScope != null && oldScope.base.isNotBlank() &&
            oldScope.sourcePackage == scope.sourcePackage && oldScope.windowId == scope.windowId &&
            oldScope.contact == scope.contact && oldScope.composerTop == scope.composerTop) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (emptyFrameScope !== oldScope) {
                emptyFrameScope = oldScope
                emptyFrameAt = now
                mainHandler.postDelayed({ if (!destroyed && emptyFrameScope === oldScope) safeCaptureActiveWindow() }, 650L)
            }
            if (now - emptyFrameAt < 600L) {
                prefs.edit().putBoolean("compose_active",false).putString("capture_state","本次文字为空，正在复核同一会话").apply()
                return
            }
        }
        emptyFrameScope = null
        if (scope != ocrScope) {
            ocrScope = scope
            prefs.edit().putString("latest_ocr_text", "").putString("latest_visual_evidence", "").putInt("ocr_message_candidates", 0).apply()
            if (snapshot.isNotBlank() && snapshot == lastSnapshot && prefs.getString("latest_text", "") != snapshot) {
                lastSnapshot = ""
            }
            if (snapshot.isBlank()) {
                lastSnapshot = ""
                analysisGeneration++
                analysisJob?.cancel()
                idleGeneration++
                idleJob?.cancel()
                mainHandler.removeCallbacks(idleCheck)
                prefs.edit().putString("latest_text", "").putString("latest_analysis", "")
                    .putString("idle_openers", "").putString("last_incoming_message", "").apply()
            }
        }
        if (snapshot.isBlank() && scope == null && lastSnapshot.isNotBlank()) {
            clearCapture(prefs, "当前未读到聊天文字，可使用读相册截图")
            return
        }
        val changed = snapshot.isNotBlank() && (ConversationSnapshot.from(snapshot,Cards.session).fingerprint != ConversationSnapshot.from(lastSnapshot,Cards.session).fingerprint || prefs.getString("latest_text", "").isNullOrBlank())
        if (changed) {
            lastSnapshot = snapshot
            prefs.edit()
                .putString("latest_text", snapshot)
                .putString("latest_analysis", "")
                .putString("source_package", sourcePackage)
                .putString("capture_state", "已读取聊天文字 · 本地分析中")
                .putLong("captured_at", System.currentTimeMillis())
                .putString("suggestion_mode", "reply")
                .putString("idle_openers", "").apply()
            sendBroadcast(Intent(ACTION_SCREEN_TEXT_UPDATED).setPackage(packageName))
            // Offline analysis is independent of DeepSeek and keyboard focus.
            // Every new chat snapshot gets a local interpretation; only the cloud
            // enhancement inside scheduleAnalysis is gated by composeActive.
            scheduleAnalysis(snapshot, prefs)

            // Idle follow-up is valid only when the chronologically last visible
            // bubble is confidently attributed to the other person. Do not fall back
            // to an older incoming bubble when the user or an unknown sender is last.
            val chronologicalLast = chatLines.lastOrNull()
            val latestIncoming = chronologicalLast?.takeIf {
                it.attribution.sender == MessageAttribution.Sender.OTHER &&
                    it.attribution.confidence >= 70
            }?.text.orEmpty()
            if (latestIncoming.isNotBlank() && latestIncoming != lastIncomingMessage) {
                lastIncomingMessage = latestIncoming
                prefs.edit().putString("last_incoming_message", latestIncoming)
                    .putLong("last_incoming_at", System.currentTimeMillis())
                    .putString("idle_shown_for", "").apply()
                idleGeneration++
                idleJob?.cancel()
                mainHandler.removeCallbacks(idleCheck)
                mainHandler.postDelayed(idleCheck, 10_000L)
            } else if (latestIncoming.isBlank()) {
                lastIncomingMessage = ""
                idleGeneration++
                idleJob?.cancel()
                mainHandler.removeCallbacks(idleCheck)
                prefs.edit().putString("last_incoming_message", "")
                    .putLong("last_incoming_at", 0L)
                    .putString("idle_openers", "")
                    .putString("suggestion_mode", "reply").apply()
            }
        } else if (composeActive && !lastComposeActive && !prefs.getString("latest_text","").isNullOrBlank()) {
            // Opening the compose box/keyboard must refresh advice even if messages did not change.
            prefs.edit().putString("suggestion_mode", "reply")
                .putString("idle_openers", "").apply()
            scheduleAnalysis(prefs.getString("latest_text","").orEmpty(), prefs)
        } else if (snapshot.isBlank()) {
            val state = when {
                weChat?.ocrOnly == true -> "已确认微信标题和聊天信息按钮，仅用截图识别"
                scope == null -> "未读到消息，缺少" + (if (contactName.isBlank()) "聊天标题" else "输入栏位置") + "；请打开单聊并点一下输入框"
                !prefs.getString("latest_ocr_text", "").isNullOrBlank() -> "正在使用截图识别的聊天文字"
                prefs.getBoolean("manual_screen_recognition", false) -> "已确认聊天页，等待截图文字；请把小云移开消息区"
                else -> "未读到消息，请开启截图识别"
            }
            prefs.edit().putString("capture_state", state).apply()
        }
        lastFocusState = uiState.inputFocused
        lastComposeActive = composeActive
    }

    private fun scheduleAnalysis(
        snapshot: String,
        prefs: android.content.SharedPreferences
    ) {
        if (snapshot.isBlank() || !ScreenCaptureGate.allowsAnalysis()) return
        val generation = ++analysisGeneration
        val epoch = Cards.epoch
        val startTime = android.os.SystemClock.elapsedRealtime()
        analysisJob?.cancel()
        prefs.edit()
            .putString("suggestion_mode", "reply")
            .putString("analysis_state", AnalysisState.QUEUED)
            .putLong("analysis_started_at", System.currentTimeMillis())
            .apply()
        analysisJob = serviceScope.launch {
            // Coalesce accessibility-event bursts. Capture may poll every 2 seconds,
            // but model inference should wait for a stable snapshot.
            delay(180L)
            if (epoch != Cards.epoch || generation != analysisGeneration || !ScreenCaptureGate.allowsAnalysis()) return@launch
            // Local reasoning is allowed whenever chat text is available.
            // compose_active is checked only before the optional paid cloud enhancement.
            // Merge the two vertically ordered views by their shared message lines.
            // Never append the entire OCR transcript after accessibility text: doing so
            // falsely makes OCR's last line the newest message even when it is stale.
            val mergedSnapshot = prefs.getString("latest_text", "").orEmpty()
            if (mergedSnapshot.isBlank()) return@launch
            val header = mergedSnapshot.lineSequence().filter {
                it.startsWith("[聊天应用包名] ") || it.startsWith("[当前聊天对象] ")
            }.take(2).joinToString("\n")
            val snap = ConversationSnapshot.from(mergedSnapshot, Cards.bound, generation)
            Cards.remember(this@ScreenReaderService,snap)
            val card=Cards.current(this@ScreenReaderService)
            val name=prefs.getString("contact_display_name","").orEmpty()
            val opt=Cards.options(this@ScreenReaderService,card,Guidance.group(name))
            val special=Guidance.decide(snap.rows,opt)
            val combinedContext = "[聊天应用包名] "+snap.platform+"\n"+
                (if(snap.person.isBlank()) "" else "[当前聊天对象] "+snap.person+"\n")+
                CoachReplyContract.recentChat(mergedSnapshot, 8200)
            prefs.edit().putInt("generation",generation).putInt("messageCount",snap.rows.size)
                .putInt("unknownCount",snap.rows.count{it.startsWith("未知：")}).apply()

            // Always put a local answer on screen first. A slow or failed cloud request
            // must never leave the panel empty or stuck on "analyzing".
            prefs.edit().putString("analysis_state", AnalysisState.LOCAL_RUNNING).apply()
            val localResult = runCatching {
                special?.display() ?: LocalAiEngine.analyze(this@ScreenReaderService, combinedContext, useModel = false)
            }
            localResult.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
            localResult.onFailure { error ->
                Log.w("GrokSocial", "Local analysis failed; using safe fallback", error)
            }
            var localFallback = localResult.getOrElse { error ->
                "本机分析暂不可用：${error.message ?: "未识别到可用聊天内容"}\n" +
                    "建议：请确认聊天文字已读取，并核对消息发送者归属。"
            }
            if (epoch != Cards.epoch || generation != analysisGeneration) return@launch
            prefs.edit()
                .putLong("firstMs",android.os.SystemClock.elapsedRealtime()-startTime)
                .putString("latest_analysis", localFallback)
                .putString("analysis_state", if (localResult.isSuccess) AnalysisState.LOCAL_READY else AnalysisState.FAILED)
                .putLong("analysis_at", System.currentTimeMillis())
                .apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))

            if(special!=null) {
                mainHandler.removeCallbacks(idleCheck)
                prefs.edit().putString("analysis_state",AnalysisState.COMPLETE_LOCAL).apply()
                return@launch
            }
            delay(1_220L)
            if (epoch != Cards.epoch || generation != analysisGeneration || !ScreenCaptureGate.allowsAnalysis()) return@launch
            if (LocalModelRuntime.state.value.status == LocalModelRuntime.Status.LOADING) {
                withTimeoutOrNull(12_000L) { LocalModelRuntime.state.first { it.status != LocalModelRuntime.Status.LOADING } }
                if (epoch != Cards.epoch || generation != analysisGeneration || !ScreenCaptureGate.allowsAnalysis()) return@launch
            }
            if (LocalModelRuntime.isReady && LatestMessageGate.canReply(combinedContext)) {
                val enhanced = withTimeoutOrNull(25_000L) {
                    LocalAiEngine.analyze(this@ScreenReaderService, combinedContext)
                }
                if (epoch != Cards.epoch || generation != analysisGeneration) return@launch
                if (enhanced != null && enhanced.startsWith("【本地大模型") && CoachReplyContract.replyOptions(enhanced).any { Guidance.safe(it) }) {
                    localFallback = enhanced
                    prefs.edit().putString("latest_analysis", localFallback)
                        .putLong("analysis_at", System.currentTimeMillis()).apply()
                    sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                }
            }
            if (!ScreenCaptureGate.allowsAnalysis() || !LatestMessageGate.canReply(combinedContext) || !prefs.getBoolean("compose_active", false) ||
                !prefs.getBoolean("deepseek_enabled", false)) {
                prefs.edit().putString("analysis_state", if (localResult.isSuccess) AnalysisState.COMPLETE_LOCAL else AnalysisState.COMPLETE_LOCAL_FALLBACK).apply()
                return@launch
            }

            prefs.edit().putString("analysis_state", AnalysisState.CLOUD_PENDING).apply()
            val cloudResult = runCatching {
                DeepSeekClient.analyze(this@ScreenReaderService, combinedContext, "reply")
            }
            cloudResult.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
            if (epoch != Cards.epoch || generation != analysisGeneration || !prefs.getBoolean("compose_active", false) ||
                !prefs.getBoolean("deepseek_enabled", false)) return@launch

            val finalResult = cloudResult.fold(
                onSuccess = { response ->
                    val failed = CoachReplyContract.replyOptions(response).none { Guidance.safe(it) } || response.startsWith("DeepSeek 请求失败") ||
                        response.contains("没有可用的 API Key") ||
                        response.contains("返回了空结果")
                    if (failed) {
                        "$localFallback\n\n【云端分析未成功】\n$response"
                    } else response
                },
                onFailure = { error ->
                    "$localFallback\n\n【云端分析未成功】\n" +
                        "原因：${error.message ?: error.javaClass.simpleName}\n" +
                        "本机建议仍可使用；请检查网络和 DeepSeek API Key。"
                }
            )
            prefs.edit()
                .putString("latest_analysis", finalResult)
                .putString("analysis_state", if (finalResult == localFallback) { if (localResult.isSuccess) AnalysisState.COMPLETE_LOCAL else AnalysisState.COMPLETE_LOCAL_FALLBACK } else AnalysisState.COMPLETE)
                .putLong("analysis_at", System.currentTimeMillis())
                .apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
        }
    }

    private fun normalizeChatText(value: String): String =
        value.replace(Regex("[\\r\\n\\t ]+"), " ").trim()


    private fun collectChatLines(root: AccessibilityNodeInfo, prefs: android.content.SharedPreferences, composerTop: Int?): Pair<List<ChatLine>, String> {
        var nodeCount=0
        val avatars = mutableListOf<MessageAttribution.Avatar>()
        val found = mutableListOf<ChatLine>()
        val headerCandidates = mutableListOf<ChatLine>()
        val timeLabels = mutableListOf<Pair<Int, String>>()
        val metrics = realDisplayMetrics()
        val width = metrics.widthPixels
        val height = metrics.heightPixels

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 64 || ++nodeCount > 5000) return
            // Never ingest nodes owned by Grok Social itself. The floating coach is
            // drawn above the chat app and must not become part of the conversation.
            if (node.packageName?.toString() == packageName) return
            val editable = node.isPassword || node.isEditable ||
                node.className?.toString()?.contains("EditText", true) == true
            if (!editable && node.isVisibleToUser) {
                val raw = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (desc.endsWith("头像") && node.className?.toString()?.contains("Image") == true) {
                    val b = Rect().also { node.getBoundsInScreen(it) }
                    avatars.add(MessageAttribution.Avatar(b.left,b.top,b.right,b.bottom))
                    return
                }
                val value = when {
                    raw.length in 1..500 -> raw
                    raw.isBlank() && desc.length in 1..120 -> desc
                    else -> ""
                }
                var timestampNode = false
                if (value.isNotBlank() && ChatHistoryCore.isVisibleTimeLabel(value)) {
                    val timeBounds = Rect()
                    node.getBoundsInScreen(timeBounds)
                    val centerX = (timeBounds.left + timeBounds.right) / 2
                    if (kotlin.math.abs(centerX - width / 2) <= width * 0.15f &&
                        timeBounds.top >= height * 0.14f && timeBounds.bottom <= (composerTop ?: (height * 0.82f).toInt())) {
                        timestampNode = true
                        if (timeLabels.none { kotlin.math.abs(it.first - timeBounds.top) <= 12 && it.second == value })
                            timeLabels.add(timeBounds.top to value)
                    }
                }
                if (value.isNotBlank() && !timestampNode && (!looksSensitive(value) || (value.contains("验证码") && value.none{it.isDigit()} && value.length<40)) && !isUiChrome(value) && !isAssistantOverlayText(value)) {
                    val bounds = Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        val hintParts = mutableListOf<String>()
                        var ancestor: AccessibilityNodeInfo? = node
                        var ancestorDepth = 0
                        while (ancestor != null && ancestorDepth < 6) {
                            hintParts += ancestor.viewIdResourceName.orEmpty()
                            ancestor.contentDescription?.toString()?.takeIf { it != value && it.length <= 48 }?.let { hintParts += it }
                            hintParts += ancestor.className?.toString().orEmpty()
                            ancestor = ancestor.parent
                            ancestorDepth++
                        }
                        val semanticPath = hintParts.joinToString(" ")
                        // Contact title is collected separately from message candidates.
                        if (bounds.top >= 0 && bounds.top < height * 0.17f &&
                            bounds.width() < width * 0.85f && value.length in 1..32 && !value.contains("\n")) {
                            val titleAttribution = MessageAttribution.classify(bounds.left, bounds.right, width, semanticPath)
                            headerCandidates.add(ChatLine(value, bounds.left, bounds.top, bounds.right, bounds.bottom, titleAttribution))
                        }
                        val decision = ChatBubbleClassifier.classify(
                            ChatBubbleClassifier.Candidate(
                                text = value, top = bounds.top, bottom = bounds.bottom,
                                left = bounds.left, right = bounds.right,
                                screenWidth = width, screenHeight = height,
                                className = node.className?.toString().orEmpty(),
                                clickable = node.isClickable, editable = editable,
                                contentDescriptionOnly = raw.isBlank(), semanticPath = semanticPath,
                                chatBottom = composerTop
                            )
                        )
                        if (decision.accepted) {
                            val attribution = MessageAttribution.classify(
                                bounds.left, bounds.right, width, semanticPath
                            )
                            val line = ChatLine(value, bounds.left, bounds.top, bounds.right, bounds.bottom, attribution)

                            if (bounds.width() < width * 0.92f) found.add(line)
                        }
                    }
                }
            }
            for (index in 0 until node.childCount) visit(node.getChild(index), depth + 1)
        }
        visit(root, 0)

        prefs.edit().putInt("nodeCount",nodeCount).apply()
        // Accessibility trees often expose the same bubble text through nested
        // parent/child nodes. Merge same-text nodes that occupy the same visual row,
        // while preserving repeated messages on different rows.
        val unique = found
            .sortedWith(compareBy<ChatLine> { it.top }.thenBy { it.left })
            .fold(mutableListOf<ChatLine>()) { acc, line ->
                val centerX = (line.left + line.right) / 2
                val duplicateIndex = acc.indexOfLast { previous ->
                    previous.text.equals(line.text, ignoreCase = true) &&
                        kotlin.math.abs(previous.top - line.top) <= 36 &&
                        kotlin.math.abs((previous.left + previous.right) / 2 - centerX) <= 120
                }
                if (duplicateIndex < 0) {
                    acc.add(line)
                } else {
                    val previous = acc[duplicateIndex]
                    val preferred = if (line.attribution.confidence > previous.attribution.confidence) line else previous
                    acc[duplicateIndex] = preferred.copy(
                        left = minOf(previous.left, line.left),
                        top = minOf(previous.top, line.top),
                        right = maxOf(previous.right, line.right),
                        bottom = maxOf(previous.bottom, line.bottom)
                    )
                }
                acc
            }
            .takeLast(60)
        val contact = headerCandidates
            .filter { it.text.length in 1..32 && it.text !in setOf("+", "＋", "…", "⋯", "···", "返回", "聊天信息", "查看聊天信息", "聊天详情", "群聊信息", "更多功能") }
            .sortedWith(compareBy<ChatLine> { it.top }.thenBy { kotlin.math.abs((it.left + it.right) / 2 - width / 2) })
            .firstOrNull()?.text.orEmpty()
        val corrected = unique.map { rawLine ->
            val line = rawLine.copy(attribution = MessageAttribution.withAvatar(rawLine.attribution,
                rawLine.left, rawLine.right, rawLine.top, rawLine.bottom, width, avatars))
            val source = root.packageName?.toString().orEmpty()
            val sameConversation = Cards.session == "$source/${root.windowId}/$contact"
            val correctionContact = if (sameConversation) Cards.bound.ifBlank { contact } else contact
            val correction = prefs.getString(MessageAttribution.correctionKey(source, correctionContact, normalizeChatText(line.text)), "").orEmpty()
            val sender = when (correction) {
                "ME" -> MessageAttribution.Sender.ME
                "OTHER" -> MessageAttribution.Sender.OTHER
                "UNKNOWN" -> MessageAttribution.Sender.UNKNOWN
                else -> null
            }
            if (sender == null) line else line.copy(
                attribution = MessageAttribution.Result(sender, 100, "用户手动纠正")
            )
        }
        val timed = corrected.map { line -> line.copy(visibleTime = timeLabels.filter { it.first < line.top }.maxByOrNull { it.first }?.second.orEmpty()) }
        return timed to contact
    }

    private data class WeChatWindowInspection(
        val decision: WeChatChatWindowDetector.Decision,
        val composerTop: Int?,
        val diagnostics: String,
        val ocrOnly: Boolean
    )

    @Suppress("DEPRECATION")
    private fun realDisplayMetrics(): DisplayMetrics = DisplayMetrics().also {
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(it)
    }

    /**
     * Calculate the visible app viewport from actual screen coordinates, not an
     * arbitrary fraction of the display. A resized chat can end above the IME.
     * When an OEM does not expose the edit node, conversation-specific toolbar
     * controls or semantic message structure can independently confirm the page.
     */
    private fun inspectWeChatWindow(root: AccessibilityNodeInfo): WeChatWindowInspection {
        val metrics = realDisplayMetrics()
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val rootBounds = Rect().also { root.getBoundsInScreen(it) }
        val viewportTop = rootBounds.top.coerceIn(0, (height - 1).coerceAtLeast(0))
        val appBottom = rootBounds.bottom.takeIf { it > viewportTop }?.coerceAtMost(height) ?: height
        val ime = runCatching { windows.filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(emptyList())
        val imeTop = ime.mapNotNull { window ->
            val bounds = Rect().also { window.getBoundsInScreen(it) }
            bounds.top.takeIf { it > viewportTop && it < height && bounds.height() > 0 }
        }.minOrNull()
        val viewportBottom = minOf(appBottom, imeTop ?: appBottom)
        val keyboardVisible = imeTop != null
        var composerTop: Int? = null
        var editableCount = 0
        var hasConversationTitle = false
        var hasBubbleLikeText = false
        var hasMessageSemantics = false
        var hasConversationInfo = false
        var hasSearchField = false
        val toolbar = mutableMapOf<String, Int>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var visited = 0
        while (stack.isNotEmpty() && visited < 5000) {
            visited++
            val node = stack.removeLast()
            if (node.isVisibleToUser && node.packageName?.toString() != packageName) {
                val bounds = Rect()
                runCatching { node.getBoundsInScreen(bounds) }
                val cls = node.className?.toString().orEmpty()
                val value = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                val editable = !node.isPassword && (node.isEditable || cls.contains("EditText", true))
                if (editable) {
                    editableCount++
                    val isSearch = listOf(description, node.hintText?.toString().orEmpty()).any {
                        it.startsWith("搜索") || it.equals("search", true)
                    }
                    if (isSearch || (bounds.height() > 0 &&
                            bounds.top < viewportTop + (viewportBottom - viewportTop) * 0.20f))
                        hasSearchField = true
                    if (!isSearch && bounds.width() > 0 && WeChatChatWindowDetector.composerAtBottom(
                            bounds.top, bounds.bottom, viewportTop, viewportBottom,
                            node.isFocused || node.isAccessibilityFocused
                        )) composerTop = maxOf(composerTop ?: 0, bounds.top)
                }
                val title = value.ifBlank { description }
                if (title !in setOf("查看聊天信息","聊天详情","群聊信息") && title.length in 1..32 && !isUiChrome(title) && title !in setOf("+", "＋", "…", "⋯", "···") &&
                    bounds.height() > 0 && bounds.top >= viewportTop && bounds.top < viewportTop + height * 0.16f &&
                    bounds.width() < width * 0.85f)
                    hasConversationTitle = true
                if (bounds.top >= viewportTop && bounds.top < viewportTop + height * 0.16f &&
                    listOf(value, description).any { it.trim() in setOf("聊天信息", "查看聊天信息", "群聊信息", "聊天详情") })
                    hasConversationInfo = true
                val role = if (editable) null else (WeChatChatWindowDetector.toolbarRole(description)
                    ?: WeChatChatWindowDetector.toolbarRole(value))
                if (role != null && bounds.width() > 0 && WeChatChatWindowDetector.composerAtBottom(
                        bounds.top, bounds.bottom, viewportTop, viewportBottom, true
                    )) toolbar[role] = minOf(toolbar[role] ?: bounds.top, bounds.top)
                if (!editable && value.length in 1..500 && !isUiChrome(value) &&
                    bounds.top >= viewportTop + height * 0.14f &&
                    bounds.bottom <= viewportBottom && bounds.width() < width * 0.92f &&
                    bounds.width() >= 12 && bounds.height() >= 10) {
                    hasBubbleLikeText = true
                    val semantic = buildList {
                        var ancestor: AccessibilityNodeInfo? = node
                        repeat(5) {
                            val item = ancestor ?: return@repeat
                            add(item.viewIdResourceName.orEmpty())
                            add(item.contentDescription?.toString().orEmpty())
                            ancestor = item.parent
                        }
                    }.joinToString(" ").lowercase()
                    if (listOf("message_content", "msg_content", "chat_item", "bubble", "message_list", "聊天消息", "消息气泡").any { semantic.contains(it) })
                        hasMessageSemantics = true
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        val hasChatToolbar = toolbar.size >= 2 && toolbar.keys.any { it == "voice" || it == "emoji" || it == "more" }
        val signals = WeChatChatWindowDetector.Signals(
            composerTop != null, hasConversationTitle, hasBubbleLikeText,
            hasChatToolbar, keyboardVisible, hasMessageSemantics, hasSearchField, hasConversationInfo, toolbar.isNotEmpty()
        )
        val decision = WeChatChatWindowDetector.classify(signals)
        // Without a recognised editable node, exclude the toolbar row or a
        // conservative composer band above the confirmed keyboard from OCR.
        val fallbackTop = toolbar.values.minOrNull() ?:
            WeChatChatWindowDetector.fallbackComposerTop(viewportTop, viewportBottom, metrics.density)
        // The title + conversation-info affordance can confirm a scoped, explicitly
        // authorized OCR view even if an OEM exposes a misplaced/empty edit node.
        val ocrOnly = !decision.isConversation &&
            WeChatChatWindowDetector.permitsScopedOcrFallback(signals) && fallbackTop != null
        val confirmedTop = if (decision.isConversation) (composerTop ?: fallbackTop)
            else if (ocrOnly) fallbackTop else null
        CaptureTrace.nodes=visited
        val diagnostics = "${decision.reason}；输入节点 ${editableCount}，工具栏 ${toolbar.size}，标题 ${if (hasConversationTitle) 1 else 0}，键盘 ${if (keyboardVisible) 1 else 0}"
        return WeChatWindowInspection(decision, confirmedTop, diagnostics, ocrOnly)
    }
    private fun isSupportedChatApp(packageName: String): Boolean =
        ChatAppAdapter.resolve(packageName) != null

    /**
     * Text labels rendered by our own floating coach are controls/help text,
     * not chat messages. Filter both individual labels and merged accessibility
     * descriptions before attribution or transcript construction.
     */
    private fun isAssistantOverlayText(value: String): Boolean {
        val v = value.replace(Regex("[\\r\\n\\t ]+"), "").lowercase()
        val markers = listOf(
            "纠正归属", "关闭截图识别", "开启截图识别", "收起", "调整大小",
            "复制后粘贴", "复制建议", "军师", "归属原则", "本地能力",
            "回复建议", "军师实时建议", "军军师实时建议", "实时建议",
            "针对对方最新消息", "未知消息不猜测", "截图识别", "悬浮窗",
            "正在结合刚才的聊天内容", "分析模式", "局势判断", "节奏建议",
            "首选回复", "轻松备选", "直接备选", "一句话拆解",
            "表达策略", "情绪价值", "人设一致性", "互动投入",
            "关系阶段", "阶段话题", "复制阶段话题", "标记已聊清", "讨论进度", "历史整理", "聊天识别", "小云聊天", "识别统计", "本地军师", "本地识别待确认"
        )
        return markers.any { it.lowercase() in v }
    }

    private fun isUiChrome(value: String): Boolean {
        val v = value.trim()
        val exact = setOf(
            "＋", "+", "发送", "语音", "按住说话", "更多", "表情", "图片", "相册", "拍摄",
            "返回", "搜索", "设置", "聊天信息", "消息", "通讯录", "发现", "我",
            "正在输入", "输入消息", "输入内容", "按住 说话", "取消", "完成"
        )
        return v in exact || v.startsWith("输入") || v.startsWith("搜索") ||
            v.matches(Regex("^\\d{1,2}:\\d{2}$"))
    }

    private fun inspectUi(root: AccessibilityNodeInfo?): UiState {
        if (root == null) return UiState()
        val keyboardVisible = runCatching { windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)
        var focused = false
        var draft = ""
        var composerTop: Int? = null
        val descriptions = mutableListOf<String>()
        val imageRegions = mutableListOf<Rect>()
        val metrics = realDisplayMetrics()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 64) return
            val editable = node.isEditable || node.className?.toString()?.contains("EditText", true) == true
            if (editable && node.isVisibleToUser) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (!node.isPassword && bounds.top > resources.displayMetrics.heightPixels * 0.30f &&
                    bounds.height() > 0 && (composerTop == null || bounds.top > composerTop!!)) composerTop = bounds.top
                if (node.isFocused || node.isAccessibilityFocused) focused = true
                if (draft.isBlank()) draft = node.text?.toString().orEmpty()
            }
            val cls = node.className?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (desc.isNotBlank() && (cls.contains("Image", true) || desc.contains("照片") ||
                    desc.contains("图片") || desc.contains("头像") || desc.contains("相册"))) {
                if (descriptions.size < 40) descriptions.add(desc.take(120))
                if (listOf("图片","照片","表情包","表情图片","photo","image message").any { it in desc } &&
                    listOf("头像","按钮","相册","背景").none { it in desc }) {
                    val bounds = Rect(); node.getBoundsInScreen(bounds)
                    if (bounds.width() >= metrics.widthPixels * 0.14f && bounds.height() >= metrics.widthPixels * 0.12f &&
                        bounds.top >= metrics.heightPixels * 0.14f && bounds.bottom <= metrics.heightPixels * 0.86f &&
                        bounds.left >= 0 && bounds.right <= metrics.widthPixels) imageRegions.add(bounds)
                }
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return UiState(focused, draft, keyboardVisible, descriptions.distinct(), composerTop, imageRegions.maxByOrNull { it.bottom })
    }

    private fun updateImageOpeners(snapshot: String, descriptions: List<String>, prefs: android.content.SharedPreferences) {
        val context = (snapshot + "\n" + descriptions.joinToString("\n")).takeLast(3000)
        val lower = context.lowercase()
        val imageContext = descriptions.isNotEmpty() ||
            listOf("朋友圈", "照片", "图片", "相册", "个人主页", "个人资料", "封面", "photo", "image").any { it in lower }
        if (!imageContext) {
            prefs.edit().putString("image_openers", "").apply()
            return
        }
        val topic = when {
            listOf("旅行", "旅游", "海边", "风景").any { it in context } ->
                listOf("照片里的风景很不错，这是哪里？", "你更喜欢自然风景，还是城市旅行？")
            listOf("咖啡", "美食", "餐厅", "蛋糕", "火锅").any { it in context } ->
                listOf("看到这张美食照片，我先好奇店名了，值得推荐吗？", "你平时也喜欢探索好吃的店吗？")
            listOf("宠物", "猫", "狗", "小狗", "小猫").any { it in context } ->
                listOf("照片里的小家伙好可爱，它叫什么名字？", "它平时也这么活泼吗？")
            else -> listOf("刚看到你分享的内容，最吸引我的是这个细节，能讲讲背后的故事吗？")
        }
        prefs.edit().putString("image_openers", topic.joinToString("\n") { "• $it" })
            .putLong("image_openers_at", System.currentTimeMillis()).apply()
    }

    private fun looksSensitive(value: String): Boolean {
        val text = value.lowercase()
        return text.contains("password") || text.contains("验证码") ||
            text.contains("verification code") || text.contains("信用卡") ||
            text.contains("银行卡") || text.contains("密码")
    }

    private fun fillInput(text: String): Boolean {
        val root = foregroundChatRoot() ?: return false
        if (!isSupportedChatApp(root.packageName?.toString().orEmpty())) return false
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun find(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || nodes.size > 100) return
            if (node.isEditable && !node.isPassword) nodes.add(node)
            for (i in 0 until node.childCount) find(node.getChild(i), depth + 1)
        }
        find(root, 0)
        val target = nodes.firstOrNull { it.isFocused } ?: nodes.firstOrNull { it.isAccessibilityFocused }
            ?: return false
        if (target.text?.isNotBlank()==true && !target.isShowingHintText) return false
        return runCatching {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }.getOrDefault(false)
    }

    override fun onInterrupt() {
        livePrefs().edit()
            .putString("capture_state", "无障碍读取被系统中断").apply()
    }

    override fun onDestroy() {
        if(activeInstance===this) clearCapture(livePrefs(),"无障碍服务已停止")
        destroyed = true
        analysisGeneration++
        idleGeneration++
        mainHandler.removeCallbacks(pollWindow)
        mainHandler.removeCallbacks(idleCheck)
        if (activeInstance === this) activeInstance = null
        analysisJob?.cancel()
        idleJob?.cancel()
        serviceScope.cancel()
        livePrefs().edit()
            .putBoolean("compose_active", false).putLong("compose_active_at", 0L).apply()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SCREEN_TEXT_UPDATED = "com.suncli.groksocial.SCREEN_TEXT_UPDATED"
        const val ACTION_ANALYSIS_UPDATED = "com.suncli.groksocial.ANALYSIS_UPDATED"
        @Volatile private var activeInstance: ScreenReaderService? = null

        fun verify(expected:String, epoch:Int):Boolean {
            val s=activeInstance ?: return false
            if (!ScreenCaptureGate.allowsAnalysis() || expected.isBlank() || epoch!=Cards.epoch) return false
            s.safeCaptureActiveWindow()
            return epoch==Cards.epoch && expected==s.livePrefs().getString("latest_text","") && ScreenCaptureGate.allowsAnalysis()
        }
        fun frameTarget():FrameTarget? = runCatching { activeInstance?.targetForFrame() }.getOrNull()
        fun safeFrameText(text:String):Boolean=activeInstance?.let{!it.looksSensitive(text) && !it.isAssistantOverlayText(text)}==true
        fun isConnected(): Boolean = activeInstance?.destroyed == false
        fun currentOcrScope(): CaptureScope? = activeInstance?.ocrScope
        fun currentImageRegion(scope: CaptureScope): Rect? = activeInstance?.let { if (it.ocrScope === scope && ScreenCaptureGate.allowsAnalysis()) it.activeImageRegion?.let(::Rect) else null }
        fun acceptVisualEvidence(scope: CaptureScope, evidence: String, frameAt: Long) {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (!ScreenCaptureGate.allowsAnalysis() || service.destroyed || !CaptureScope.accepts(scope, service.ocrScope, frameAt, android.os.SystemClock.elapsedRealtime())) return@post
                if (frameAt < service.newestVisualFrame) return@post
                service.newestVisualFrame = frameAt
                service.livePrefs().edit().putString("latest_visual_evidence", evidence.take(650)).apply()
            }
        }

        fun invalidateOcr() {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (service.destroyed) return@post
                val prefs = service.livePrefs()
                if (service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
                    service.clearCapture(prefs, "屏幕已锁定；解锁后自动恢复聊天文字读取")
                    return@post
                }
                val hadOcr = !prefs.getString("latest_ocr_text", "").isNullOrBlank()
                prefs.edit().putString("latest_ocr_text", "").putInt("ocr_message_candidates", 0).apply()
                if (hadOcr) {
                    service.analysisGeneration++
                    service.analysisJob?.cancel()
                    val base = service.ocrScope?.base.orEmpty()
                    prefs.edit().putString("latest_text", base).putString("latest_analysis", "").apply()
                    if (base.isNotBlank()) service.scheduleAnalysis(base, prefs)
                }
            }
        }

        fun acceptHistoryOcr(scope: CaptureScope, rows: List<HistoryMessage>, frameAt: Long) {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (service.destroyed || !ScreenCaptureGate.canRead() || !ScreenCaptureGate.historyPaused) return@post
                val prefs = service.livePrefs()
                if (!prefs.getBoolean("manual_screen_recognition", false)) return@post
                val target = ChatHistoryStore.Scope(scope.sourcePackage, Cards.bound)
                if (ChatHistoryStore.active() != target) return@post
                service.safeCaptureActiveWindow()
                if (ChatHistoryStore.active() != target ||
                    !CaptureScope.accepts(scope, service.ocrScope, frameAt, android.os.SystemClock.elapsedRealtime())) return@post
                val size = if (service.historyAccessibilityKnown) ChatHistoryStore.enrichOcr(service,target,rows)
                    else ChatHistoryStore.record(service,target,rows)
                prefs.edit().putInt("history_count",size).putInt("ocr_message_candidates",rows.size).apply()
            }
        }

        fun acceptOcr(scope: CaptureScope, rawText: String, count: Int, frameAt: Long, tops: List<Int> = emptyList()) {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (service.destroyed) return@post
                val prefs = service.livePrefs()
                if (!ScreenCaptureGate.allowsAnalysis() || !prefs.getBoolean("manual_screen_recognition", false)) return@post
                service.safeCaptureActiveWindow()
                if (!CaptureScope.accepts(scope, service.ocrScope, frameAt, android.os.SystemClock.elapsedRealtime())) return@post
                if (frameAt < service.newestOcrFrame) return@post
                service.newestOcrFrame = frameAt
                val previous = prefs.getString("latest_ocr_text", "").orEmpty()
                val text = rawText.lines().joinToString("\n") { row ->
                    val body = row.substringAfter("：","")
                    val key = MessageAttribution.correctionKey(scope.sourcePackage, Cards.bound.ifBlank{scope.contact}, service.normalizeChatText(body))
                    if (body.isBlank() || body.trim() in setOf("+","＋","按住说话","发送") || service.isAssistantOverlayText(body) || service.looksSensitive(body)) ""
                    else when (prefs.getString(key,"")) {
                        "OTHER" -> "对方：$body"
                        "ME" -> "我：$body"
                        "UNKNOWN" -> "未知：$body"
                        else -> row
                    }
                }
                if (text.isBlank() && previous.isNotBlank() && service.emptyOcrScope !== scope) {
                    service.emptyOcrScope = scope
                    service.mainHandler.postDelayed({
                        if (service.emptyOcrScope === scope && service.ocrScope === scope && !service.destroyed)
                            invalidateOcr()
                    }, 2000L)
                    return@post
                }
                service.emptyOcrScope = null
                val effective = if (scope.base.isBlank()) {
                    if (text.isBlank()) "" else "[聊天应用包名] ${scope.sourcePackage}\n[当前聊天对象] ${scope.contact}\n$text"
                } else TranscriptMerger.mergeVisible(scope.base, text, scope.lastBubbleBottom, tops, scope.composerTop)
                val usableCount = text.lineSequence().count { it.isNotBlank() }
                prefs.edit().putString("latest_ocr_text", text)
                    .putString("ocr_state", "截图候选 $usableCount 条 · " + when {
                        text.isBlank() -> "没有可用消息"
                        scope.base.isBlank() -> "仅截图提供文字"
                        effective == scope.base -> "未发现可确认的补充消息"
                        else -> "已合并两路文字"
                    }).putInt("ocr_message_candidates", usableCount).apply()
                if (effective == prefs.getString("latest_text", "")) return@post
                prefs.edit().putString("latest_text", effective).putString("latest_analysis", "")
                    .putString("idle_openers", "").putString("suggestion_mode", "reply").apply()
                service.mainHandler.removeCallbacks(service.idleCheck)
                service.idleGeneration++
                service.idleJob?.cancel()
                if (effective.isBlank()) {
                    service.analysisGeneration++
                    service.analysisJob?.cancel()
                    return@post
                }
                val last = effective.trimEnd().substringAfterLast('\n')
                service.lastIncomingMessage = if (last.startsWith("对方：")) last.drop(3).trim() else ""
                prefs.edit().putString("last_incoming_message",service.lastIncomingMessage)
                    .putString("idle_shown_for","").putLong("last_incoming_at",System.currentTimeMillis()).apply()
                if (service.lastIncomingMessage.isNotBlank() && service.lastDraft.isBlank())
                    service.mainHandler.postDelayed(service.idleCheck,10_000L)
                service.scheduleAnalysis(effective, prefs)
            }
        }

        fun fillFocusedInput(context: android.content.Context, text: String): Boolean =
            if (ScreenCaptureGate.allowsAnalysis()) activeInstance?.let { runCatching { it.fillInput(text) }.getOrDefault(false) } ?: false else false

        /** Ask the single analysis owner to include the newest OCR supplement. */
        /** Re-read the active accessibility tree after a sender override changes. */
        fun requestCapture() {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (!service.destroyed) service.safeCaptureActiveWindow()
            }
        }

        fun requestReanalysis() {
            val service = activeInstance ?: return
            service.mainHandler.post {
                if (service.destroyed) return@post
                val prefs = service.livePrefs()
                val snapshot = prefs.getString("latest_text", "").orEmpty()
                if (snapshot.isNotBlank()) service.scheduleAnalysis(snapshot, prefs)
            }
        }
    }
}
