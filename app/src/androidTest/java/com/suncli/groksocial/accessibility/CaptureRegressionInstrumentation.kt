package com.suncli.groksocial.accessibility
import com.suncli.groksocial.v2.*

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.ComponentName
import android.os.Bundle
import android.os.SystemClock

/** Runs only in the CI test APK; accesses a synthetic conversation, never real chat data. */
class CaptureRegressionInstrumentation : Instrumentation() {
    private var voiceOnly=false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        voiceOnly=arguments?.getString("synthetic_voice")=="yes"
        start()
    }

    override fun onStart() {
        val result = Bundle()
        if(voiceOnly){
            try {
                VoiceAcceptance.run(this)
                result.putString("stream","VOICE_ACCEPTANCE_PASS")
                finish(Activity.RESULT_OK,result)
            } catch(t:Throwable) {
                android.util.Log.e("VoiceQA","synthetic test failed",t)
                finish(Activity.RESULT_CANCELED,result)
            }
            return
        }
        val context = targetContext
        val prefs = context.livePrefs()
        fun await(label: String, timeout: Long = 30_000L, predicate: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + timeout
            while (SystemClock.elapsedRealtime() < deadline) {
                if (predicate()) return
                SystemClock.sleep(300)
            }
            error(label + "; status=" + prefs.getString("capture_state", "") +
                "; AA=" + prefs.getInt("accessibility_message_candidates", 0))
        }
        fun fixture(hidden: Boolean = false, search: Boolean = false, sparse: Boolean = false) {
            context.startActivity(Intent().setComponent(ComponentName("com.tencent.mm", "com.tencent.mm.FixtureActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("hiddenComposer", hidden).putExtra("search", search).putExtra("sparse", sparse))
            SystemClock.sleep(1200)
            ScreenReaderService.requestCapture()
        }
        try {
            val a=org.json.JSONObject().put("name","同名").put("platform","com.tencent.mm").put("summary","onlyA")
            val b=org.json.JSONObject().put("name","同名").put("platform","com.tencent.mm").put("summary","onlyB")
            Cards.save(context,a)
            Cards.save(context,b)
            check(a.getString("id")!=b.getString("id"))
            Cards.bind(a.getString("id"))
            check(Cards.current(context).getString("summary")=="onlyA")
            Cards.bind(b.getString("id"))
            check(Cards.current(context).getString("summary")=="onlyB")
            Cards.bind("")
            Cards.db(context).edit().clear().commit()
            check(Cards.all(context).isEmpty())
            kotlinx.coroutines.runBlocking {
                for (question in listOf("过年回不回家","在干嘛呢？","晚饭吃火锅还是烧烤？")) {
                    val answer = com.suncli.groksocial.ai.LocalAiEngine.analyze(context,"对方：上次的事\n我：嗯\n对方："+question,false)
                    check(com.suncli.groksocial.ai.CoachReplyContract.replyOptions(answer).size==3){"expected three usable offline choices"}
                }
            }
            await("accessibility service never connected") { ScreenReaderService.isConnected() }
            ScreenCaptureGate.enable()
            ScreenCaptureGate.setExpanded(true)
            fixture()
            await("normal synthetic conversation was not read") {
                prefs.getString("latest_text", "").orEmpty().contains("晚饭想吃火锅吗") &&
                prefs.getInt("accessibility_message_candidates", 0) >= 2 &&
                prefs.getString("contact_display_name", "") == "甲"
            }
            fun awaitLocalReply() {
                await("latest incoming bubble did not yield a usable local reply") {
                    val chat = prefs.getString("latest_text", "").orEmpty()
                    val reply = prefs.getString("latest_analysis", "").orEmpty()
                    chat.trim().endsWith("对方：晚饭想吃火锅吗") &&
                        com.suncli.groksocial.ai.CoachReplyContract.replyOptions(reply).any { it.isNotBlank() }
                }
            }
            awaitLocalReply()
            check(!context.getSharedPreferences("local_screen_context",0).contains("latest_text"))
            val oldEpoch=Cards.epoch
            val oldText=prefs.getString("latest_text","").orEmpty()
            Cards.bind("fixture")
            check(!ScreenReaderService.verify(oldText,oldEpoch))
            Cards.bind("")
            val scope = ScreenReaderService.currentOcrScope() ?: error("no scoped conversation")
            check(scope.lastBubbleBottom > 0 && scope.lastBubbleBottom + 1 < scope.composerTop)
            prefs.edit().putBoolean("manual_screen_recognition",true).apply()
            val frame = SystemClock.elapsedRealtime()
            ScreenReaderService.acceptOcr(scope,"对方：今天好累啊\n我：＋",2,frame,listOf(scope.lastBubbleBottom+1,scope.lastBubbleBottom+2))
            ScreenReaderService.acceptOcr(scope,"我：旧截图",1,frame-1,listOf(scope.lastBubbleBottom+1))
            await("new lower OCR bubble lost without anchor") {
                prefs.getString("latest_text","").orEmpty().endsWith("对方：今天好累啊") &&
                    com.suncli.groksocial.ai.CoachReplyContract.replyOptions(prefs.getString("latest_analysis","").orEmpty()).isNotEmpty()
            }
            check(prefs.getString("last_incoming_message","")=="今天好累啊")
            check(prefs.getInt("ocr_message_candidates",0)==1)
            prefs.edit().putBoolean("manual_screen_recognition",false).apply()
            fixture(search = true)
            await("search page did not clear previous conversation") {
                prefs.getString("latest_text", "").isNullOrBlank() &&
                prefs.getInt("accessibility_message_candidates", 0) == 0
            }
            fixture(hidden = true)
            await("hidden composer conversation was not recovered") {
                prefs.getString("latest_text", "").orEmpty().contains("晚饭想吃火锅吗") &&
                prefs.getInt("accessibility_message_candidates", 0) >= 2
            }
            awaitLocalReply()
            prefs.edit().putBoolean("manual_screen_recognition",true).apply()
            fixture(sparse = true)
            await("OCR scope lost on sparse chat with unusable editable node") {
                ScreenReaderService.currentOcrScope()?.let { it.contact == "甲" && it.base.isBlank() } == true &&
                    prefs.getInt("accessibility_message_candidates",0) == 0
            }
            val sparseScope = ScreenReaderService.currentOcrScope() ?: error("no sparse OCR scope")
            ScreenReaderService.acceptOcr(sparseScope, "对方：晚饭想吃清汤面", 1, SystemClock.elapsedRealtime())
            await("OCR-only message not recovered") {
                prefs.getString("latest_text","").orEmpty().endsWith("对方：晚饭想吃清汤面") &&
                    prefs.getInt("ocr_message_candidates",0) == 1
            }
            context.startActivity(Intent().setComponent(ComponentName("com.tencent.mm","com.tencent.mm.FixtureActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("emptyTree",true))
            SystemClock.sleep(1500)
            ScreenReaderService.requestCapture()
            await("empty fixture was not rejected by automatic gate: "+CaptureTrace.summary()){
                CaptureTrace.page=="no-conversation-title" && ScreenReaderService.currentOcrScope()==null
            }
            FrameReadAcceptance.run(this)
            prefs.edit().putBoolean("manual_screen_recognition",false).apply()
            ScreenCaptureGate.disable()
            ScreenReaderService.requestCapture()
            await("manual stop did not clear captured text") {
                prefs.getString("latest_text", "").isNullOrBlank()
            }
            val page = startActivitySync(Intent(context,com.suncli.groksocial.AgentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            runOnMainSync {
                fun text(root:android.view.View):List<String> = when(root) {
                    is android.view.ViewGroup -> (0 until root.childCount).flatMap { text(root.getChildAt(it)) }
                    is android.widget.TextView -> listOf(root.text.toString())
                    else -> emptyList()
                }
                val labels=text(page.window.decorView)
                check(labels.containsAll(listOf("本地回答","我来说","听外部声音","耳机朗读","复制回答")))
                page.finish()
            }
            result.putString("stream", "\nCAPTURE_REGRESSION_PASS: same-name card isolation, memory-only live text, stale action rejection, unanchored lower OCR row, local reply options, normal chat, one-character contact, search rejection, hidden composer, sparse chat OCR-only recovery, manual stop\n")
            finish(Activity.RESULT_OK, result)
        } catch (t: Throwable) {
            result.putString("stream", "\nCAPTURE_REGRESSION_FAIL: " + t.message + "\n")
            finish(Activity.RESULT_CANCELED, result)
        } finally { ScreenCaptureGate.disable() }
    }
}