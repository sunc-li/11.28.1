package com.suncli.groksocial

import android.media.*
import android.os.Build
import android.speech.tts.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

class AgentSpeech(private val page:ComponentActivity,private val report:(String)->Unit) {
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val manager=page.getSystemService(AudioManager::class.java)
    private var engine:TextToSpeech?=null
    private var installed=false
    private var active:Job?=null
    private var pending:Pair<String,CompletableDeferred<Int>>?=null
    private var started:CompletableDeferred<Unit>?=null
    private var player:AudioTrack?=null
    private val fallbackHint="系统无可用离线中文音色。可在系统文字转语音设置安装中文语音包后重新进入。"
    private val localHint="内置普通话用于中文短句，英文、多音字和数字可能读错。"
    private fun complete(id:String?,code:Int) {
        page.runOnUiThread {pending?.takeIf{it.first==id}?.let{ started?.complete(Unit); it.second.complete(code) }}
    }
    init {
        report("检测系统离线中文语音…")
        engine=TextToSpeech(page){result->page.window.decorView.post {
            val t=engine ?: return@post
            installed=runCatching {
                val voices=t.voices.orEmpty().filter {
                    AgentPolicy.installed(it.locale.language,it.isNetworkConnectionRequired,
                        it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                }.sortedByDescending{it.locale.country=="CN"}
                result==TextToSpeech.SUCCESS && voices.any{t.setVoice(it)==TextToSpeech.SUCCESS} &&
                    t.setAudioAttributes(attrs)==TextToSpeech.SUCCESS &&
                    t.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                        override fun onStart(id:String){
                            page.runOnUiThread {if(pending?.first==id)started?.complete(Unit)}
                        }
                        override fun onDone(id:String)=complete(id,0)
                        override fun onError(id:String)=complete(id,-1)
                        override fun onError(id:String,code:Int)=complete(id,code)
                        override fun onStop(id:String,interrupted:Boolean)=complete(id,-2)
                    })==TextToSpeech.SUCCESS
            }.getOrDefault(false)
            if(active?.isActive!=true)report(if(installed)"系统离线中文音色已选。"
                else fallbackHint+if(Build.VERSION.SDK_INT>=29)localHint else "内置语音需要 Android 10 以上。")
        }}
    }
    fun stop(){
        if(active?.isActive==true)report("朗读已停止")
        active?.cancel();active=null;pending=null
        engine?.stop()
        runCatching { player?.pause();player?.flush() }
    }
    fun close(){stop();engine?.shutdown();engine=null}

    private fun headset():Boolean=runCatching {
        val types=setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_BLE_HEADSET)
        if(Build.VERSION.SDK_INT>=33) {
            val routes=manager.getAudioDevicesForAttributes(attrs)
            routes.isNotEmpty() && routes.all{it.type in types}
        } else manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any{it.type in types}
    }.getOrDefault(false)

    private suspend fun play(samples:ShortArray,allowSpeaker:Boolean) {
        check(allowSpeaker || headset())
        val track=AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(AudioFormat.Builder()
            .setSampleRate(24000).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            // Fully synthesized clips may be shorter than a streaming start threshold.
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size*2).build()
        player=track
        try {
            check(track.write(samples,0,samples.size)==samples.size)
            check(allowSpeaker || headset())
            track.play()
            withTimeout(5000L+samples.size*1000L/24000L) {
                while(track.playbackHeadPosition<samples.size){
                    currentCoroutineContext().ensureActive()
                    check(allowSpeaker || headset())
                    delay(35)
                }
            }
        } finally {
            if(player===track)player=null
            track.release()
        }
    }
    fun read(text:String,allowSpeaker:Boolean=false) {
        stop()
        if(text.isBlank()){report("请先生成回答");return}
        if(!allowSpeaker && !headset()){report("未检测到耳机路由，未播放。");return}
        active=page.lifecycleScope.launch {
            var reason=""
            try {
                if(installed){
                    val id=java.util.UUID.randomUUID().toString()
                    val done=CompletableDeferred<Int>()
                    val begin=CompletableDeferred<Unit>()
                    started=begin
                    pending=id to done
                    report("系统离线朗读中")
                    val accepted=engine?.speak(text.take(3500),TextToSpeech.QUEUE_FLUSH,null,id)==TextToSpeech.SUCCESS
                    val code=when {
                        !accepted -> -1
                        withTimeoutOrNull(8000L){begin.await()}==null -> null
                        else -> withTimeoutOrNull(12000L+text.length.coerceAtMost(3500)*500L){done.await()}
                    }
                    pending=null
                    if(code==0){report(if(text.length>3500)"已读前3500字" else "系统朗读结束");return@launch}
                    engine?.stop()
                    reason=if(code==null)"系统朗读超时。" else "系统朗读失败（$code）。"
                }
                if(Build.VERSION.SDK_INT<29){report(reason+fallbackHint);return@launch}
                val chunks=text.take(360).split(Regex("(?<=[。！？；\\n])")).flatMap{it.chunked(44)}
                    .filter{line->line.any{it in '一'..'鿿' || it in '0'..'9'}}
                if(chunks.isEmpty()){report(reason+"内置语音仅支持中文和数字。");return@launch}
                for((i,line) in chunks.withIndex()){
                    report(reason+"内置普通话合成中 "+(i+1)+"/"+chunks.size)
                    val pcm=withTimeout(30000){withContext(Dispatchers.Default){MandarinVoice.render(page.applicationContext,line)}}
                    report(reason+"内置普通话播放中")
                    withTimeout(40000){play(pcm,allowSpeaker)}
                }
                report(reason+"内置朗读结束"+if(text.length>360)"（仅读前360字）" else "")
            } catch(e:TimeoutCancellationException){report(reason+"内置朗读超时，请缩短文本后重试。")}
            catch(e:CancellationException){throw e}
            catch(e:Throwable){report(reason+"离线朗读失败，请检查耳机、语音包或改用文字。")}
        }
    }
}
