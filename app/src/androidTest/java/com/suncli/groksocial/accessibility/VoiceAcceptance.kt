package com.suncli.groksocial.accessibility

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.*
import android.widget.*
import com.suncli.groksocial.*
import com.suncli.groksocial.ai.*
import kotlin.math.abs
import kotlin.math.sqrt

/** CI emulator only. No microphone, contacts, cloud key, or external recordings. */
object VoiceAcceptance {
    fun run(runner:Instrumentation) = with(runner) {
        val c=targetContext
        fun log(s:String){Log.i("VoiceQA",s)}
        check(!DeepSeekSettings.hasKey(c))
        check(android.provider.Settings.Global.getInt(c.contentResolver,"airplane_mode_on")==1)
        log("offline airplane=1 cloudKey=false")
        val samples=listOf("你好，今天天气很好。","我们明天上午八点见面。","我想喝一杯热水。")
        for((idx,line) in samples.withIndex()){
            val begin=SystemClock.elapsedRealtime()
            val pcm=MandarinVoice.render(c,line)
            val input=PcmResampler(24000,1).convert(pcm)
            val peak=input.maxOf{abs(it.toInt())}
            val rms=sqrt(input.map{it.toDouble()*it}.average()).toInt()
            log("tts idx=$idx ms="+(SystemClock.elapsedRealtime()-begin)+" frames24="+pcm.size+" frames16="+input.size+" peak=$peak rms=$rms")
            check(peak in 100..32766 && rms>50 && input.size>4000)
            LocalVoiceTranscriber.Session(c).use { stt->
                val padded=input+ShortArray(35200)
                var quiet=0
                var voiced=false
                var stop=0
                var partial=false
                for(i in padded.indices step 1600){
                    val buf=padded.copyOfRange(i,minOf(i+1600,padded.size))
                    if(stt.accept(buf).isNotBlank())partial=true
                    if(buf.sumOf{abs(it.toInt()).toLong()}/buf.size>180){voiced=true;quiet=0}
                    else if(voiced)quiet+=buf.size
                    if(quiet>32000){stop=i+buf.size;break}
                }
                val result=stt.finish().replace(" ","")
                log("asr idx=$idx partial=$partial vadStop=$stop expected=$line actual=$result")
                check(result.isNotBlank())
            }
        }
        val a=startActivitySync(Intent(c,AgentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun all(v:View):List<TextView> = when(v) {
            is ViewGroup->(0 until v.childCount).flatMap{all(v.getChildAt(it))}
            is TextView->listOf(v)
            else->emptyList()
        }
        fun views()=all(a.window.decorView)
        fun click(name:String){check(views().first{it.text.toString()==name}.performClick())}
        fun waitFor(ms:Long,f:()->Boolean){
            val until=SystemClock.elapsedRealtime()+ms
            var ok=false
            while(!ok && SystemClock.elapsedRealtime()<until){
                runOnMainSync{ok=f()}
                SystemClock.sleep(180)
            }
            check(ok)
        }
        val old=(1..14).joinToString("") { "展览厅第$it 排陈列有不同模型。" }
        val test=old+"我最喜欢的风筝颜色是紫色。"+old
        val question="根据已确认的记忆，我最喜欢的风筝颜色是什么？只说颜色。"
        runOnMainSync{
            click("人格记忆 · 编辑、导入与导出")
            views().filterIsInstance<EditText>()[2].setText(test)
            click("保存配置并清空本轮")
            views().filterIsInstance<EditText>().first().setText(question)
            click("本地回答")
        }
        waitFor(140000){views().any{it.text.startsWith("本地回答 ·") || it.text.startsWith("本地生成失败")}}
        var result=""
        runOnMainSync{result=views().firstOrNull{it.text.contains("助手：")}?.text.toString().substringAfter("助手：","")}
        val state=LocalModelRuntime.state.value
        if(state.status==LocalModelRuntime.Status.ERROR)log("synthetic load status="+state.message.take(180)+" availableMiB="+state.availableMemoryMb)
        log("qwen state="+state.status+" loadMs="+state.lastLoadDurationMs+" generationMs="+state.lastGenerationDurationMs+" syntheticResult="+result.take(50))
        check(result.contains("紫") && state.generatedChunks>0)
        runOnMainSync{click("个人对话 · 确认外放一次")}
        val end=SystemClock.elapsedRealtime()+8000
        while(true){
            val n=uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("确认")?.firstOrNull{it.text?.toString()=="确认"}
            if(n?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true)break
            check(SystemClock.elapsedRealtime()<end)
            SystemClock.sleep(200)
        }
        waitFor(50000){views().any{it.text.contains("朗读结束") || it.text.contains("离线朗读失败") || it.text.contains("超时")}}
        var label=""
        runOnMainSync{
            label=views().firstOrNull{it.text.contains("朗读结束") || it.text.contains("超时") || it.text.contains("离线朗读失败")}?.text.toString()
            a.finish()
        }
        log("playback status=$label")
        check(label.contains("朗读结束"))
        log("VOICE_ACCEPTANCE_PASS")
    }
}
