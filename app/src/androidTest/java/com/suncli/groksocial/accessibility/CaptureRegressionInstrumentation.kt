package com.suncli.groksocial.accessibility

import android.app.*
import android.content.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import android.speech.tts.*
import android.util.Log
import com.suncli.groksocial.*
import com.suncli.groksocial.ai.*
import java.util.concurrent.*
import java.io.File
import java.nio.*
import kotlinx.coroutines.runBlocking

class CaptureRegressionInstrumentation : Instrumentation() {
    override fun onCreate(arguments:Bundle?) {super.onCreate(arguments);start()}
    private fun log(v:String)=Log.i("AgentQA",v)
    private fun probe(name:String,f:()->Unit) {
        val start=SystemClock.elapsedRealtime()
        try { f();log("$name OK ms="+(SystemClock.elapsedRealtime()-start)) }
        catch(t:Throwable){log("$name ERROR "+t.javaClass.simpleName+" "+t.stackTrace.firstOrNull())}
    }
    private fun waitUntil(ms:Long=8000,p:()->Boolean) {
        val end=SystemClock.elapsedRealtime()+ms
        while(!p()) {check(SystemClock.elapsedRealtime()<end);SystemClock.sleep(200)}
    }
    private fun tap(s:String) {
        waitUntil {
            var n:AccessibilityNodeInfo?=uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(s)?.firstOrNull{it.text?.toString()==s}
            while(n!=null){
                if(n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return@waitUntil true
                n=n.parent
            }
            false
        }
        SystemClock.sleep(500)
    }
    private fun voice() {
        val init=LinkedBlockingQueue<Int>()
        val t=TextToSpeech(targetContext){init.offer(it)}
        try {
            val code=init.poll(10,TimeUnit.SECONDS)
            val v=t.voices.orEmpty()
            log("tts init=$code engines="+t.engines.size+" voices="+v.size+" zhOffline="+v.count{it.locale.language=="zh" && !it.isNetworkConnectionRequired})
            val pool=v.filter{it.locale.language=="zh" && !it.isNetworkConnectionRequired}
            var valid=0
            log("ChineseAvailable="+t.isLanguageAvailable(java.util.Locale.SIMPLIFIED_CHINESE))
            for((n,selected) in pool.withIndex()) {
                val set=t.setVoice(selected)
                val done=LinkedBlockingQueue<Int>()
                t.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                    override fun onStart(id:String){}
                    override fun onDone(id:String){done.offer(0)}
                    override fun onError(id:String){done.offer(-1)}
                    override fun onError(id:String,code:Int){done.offer(code)}
                })
                val out=File(targetContext.cacheDir,"sample-$n.wav")
                val req=t.synthesizeToFile("你好，今天天气很好。",Bundle(),out,"s$n")
                val code2=done.poll(4,TimeUnit.SECONDS)
                log("voice idx=$n lang="+selected.locale+" features="+selected.features+" set=$set request=$req completion=$code2 bytes="+out.length())
                if(code2==0 && out.length()>44)valid++
            }
            check(valid>0)
        } finally {t.shutdown()}
    }
    override fun onStart() {
        val c=targetContext
        val prefs=c.getSharedPreferences("agent.private.v1",0)
        probe("network") {
            val cm=c.getSystemService(android.net.ConnectivityManager::class.java)
            log("keyPresent="+DeepSeekSettings.hasKey(c)+" airplane="+android.provider.Settings.Global.getInt(c.contentResolver,"airplane_mode_on"))
            check(!DeepSeekSettings.hasKey(c))
        }
        probe("TTS"){voice()}
        probe("micDenied"){
            check(c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0)
            val err=runCatching {runBlocking{LocalVoiceTranscriber.microphone(c,{false})}}.exceptionOrNull()
            check(err is IllegalArgumentException)
        }
        for(rate in listOf(115,155))probe("Vosk$rate"){
            LocalVoiceTranscriber.Session(c).use { stt->
                val raw=context.assets.open("$rate.pcm").use{it.readBytes()}
                val buf=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var partial=false
                while(buf.hasRemaining()){
                    val a=ShortArray(minOf(buf.remaining(),1600));buf.get(a)
                    if(stt.accept(a).isNotBlank())partial=true
                }
                val result=stt.finish().replace(" ","")
                log("synthetic ASR partial=$partial result="+result.take(80))
                check(result.isNotEmpty())
            }
        }
        val monitor=addMonitor(AgentActivity::class.java.name,null,false)
        var page:AgentActivity?=null
        probe("home"){
            startActivitySync(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            SystemClock.sleep(2500)
            fun collect(n:AccessibilityNodeInfo):List<AccessibilityNodeInfo> =
                listOf(n)+(0 until n.childCount).mapNotNull{ n.getChild(it) }.flatMap{collect(it)}
            var clicked=false
            for(step in 1..6){
                val nodes=collect(requireNotNull(uiAutomation.rootInActiveWindow))
                val target=nodes.firstOrNull{it.text?.contains("我的智能体 · 对话")==true}
                log("home step=$step root="+nodes.first().packageName+" nodes="+nodes.size+" found="+(target!=null))
                if(target!=null){
                    var parent:AccessibilityNodeInfo?=target
                    while(parent!=null && !parent.isClickable)parent=parent.parent
                    clicked=parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true
                    if(clicked)break
                }
                nodes.firstOrNull{it.isScrollable}?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(800)
            }
            check(clicked)
            page=waitForMonitorWithTimeout(monitor,6000) as AgentActivity
        }
        removeMonitor(monitor)
        if(page==null)page=startActivitySync(Intent(c,AgentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as AgentActivity
        val a=requireNotNull(page)
        fun all(v:View):List<TextView> = when(v){
            is ViewGroup->(0 until v.childCount).flatMap{all(v.getChildAt(it))}
            is TextView->listOf(v)
            else-> emptyList()
        }
        fun views()=all(a.window.decorView)
        fun click(name:String) {
            var ok=false
            runOnMainSync{ok=views().firstOrNull{it.text.toString()==name}?.performClick()==true}
            check(ok);SystemClock.sleep(450)
        }
        fun exists(s:String):Boolean {
            var yes=false
            runOnMainSync{yes=views().any{it.text.toString().startsWith(s)}}
            return yes
        }
        probe("import"){
            click("人格记忆 · 编辑、导入与导出")
            val file=File(c.cacheDir,"synthetic.json")
            file.writeText("""{"version":1,"mode":"分析","core":"测试","confirmed":"样例","seen":"","state":"","pending":"","history":"","task":""}""")
            val uri=c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {put("_display_name","sample.json");put("mime_type","application/json")})!!
            c.contentResolver.openOutputStream(uri)!!.use {it.write(file.readBytes())}
            var real=false
            try {
                click("导入 V1 / V1.1 JSON")
                SystemClock.sleep(1400)
                log("picker package="+uiAutomation.rootInActiveWindow?.packageName)
                tap("sample.json")
                tap("确认")
                real=prefs.getString("confirmed","")=="样例"
            } catch(e:Exception){
                if(uiAutomation.rootInActiveWindow?.packageName?.toString()!=c.packageName)sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                SystemClock.sleep(600)
            }
            log("picker real=$real")
            if(real)return@probe
            val picker=addMonitor(IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply{addDataType("*/*");addCategory(Intent.CATEGORY_OPENABLE)},Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(uri)),true)
            try {
                click("导入 V1 / V1.1 JSON")
                log("picker hits="+picker.hits)
                tap("确认")
                check(prefs.getString("confirmed","")=="样例" && prefs.getString("mode","")=="分析")
                check(exists("样例"))
            } finally {removeMonitor(picker)}
        }
        probe("save"){
            runOnMainSync{views().filterIsInstance<EditText>()[2].setText("样例二")}
            click("保存配置并清空本轮")
            check(prefs.getString("confirmed","")=="样例二")
        }
        probe("delete"){
            click("删除本模块全部记忆");tap("确认")
            check(prefs.getString("confirmed",null)=="")
        }
        probe("permissionUI"){
            click("我来说");tap("确认")
            waitUntil{uiAutomation.rootInActiveWindow?.packageName?.toString()?.contains("permissioncontroller")==true}
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            waitUntil{exists("无录音权限")}
        }
        probe("localQA"){
            val begin=SystemClock.elapsedRealtime()
            runOnMainSync{views().filterIsInstance<EditText>().first().setText("二加二等于几？只回答一个数字。")}
            click("本地回答")
            waitUntil(150000){exists("本地回答 ·") || exists("本地生成失败")}
            val snap=LocalModelRuntime.state.value
            log("Qwen status="+snap.status+" loadMs="+snap.lastLoadDurationMs+" firstMs="+snap.firstTokenLatencyMs+" generationMs="+snap.lastGenerationDurationMs+" chunks="+snap.generatedChunks+" elapsed="+(SystemClock.elapsedRealtime()-begin))
            var reply=""
            runOnMainSync{reply=views().firstOrNull{it.text.toString().contains("助手：")}?.text.toString().substringAfter("助手：","")}
            log("synthetic Qwen reply="+reply.take(50))
            check(reply.isNotBlank() && snap.generatedChunks>0 && exists("本地回答 ·"))
        }
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream","QA_FINISHED")})
    }
}
