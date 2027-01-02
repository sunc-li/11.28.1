package com.suncli.groksocial

import android.Manifest
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.suncli.groksocial.ai.*
import com.suncli.groksocial.v2.*
import kotlinx.coroutines.*
import org.json.*
import java.util.concurrent.atomic.AtomicBoolean
import java.net.*

class AgentActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("agent.private.v1", MODE_PRIVATE) }
    private val fields = AgentPolicy.fields
    private val modes = AgentPolicy.modes
    private val form = mutableMapOf<String,EditText>()
    private lateinit var box:LinearLayout
    private lateinit var mode:Spinner
    private lateinit var input:EditText
    private lateinit var status:TextView
    private lateinit var answer:TextView
    private lateinit var transcript:TextView
    private lateinit var reference:TextView
    private lateinit var speak:CheckBox
    private lateinit var editor:LinearLayout
    private var turns=""
    private var quote=""
    private var heard=""
    private var memory=mapOf<String,String>()
    private var busy=false
    private val recording=AtomicBoolean()
    private var tts:TextToSpeech?=null
    private val audioAttrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var ready=false
    private var foreground=false
    private var snapshotUsed=false
    private var generation=0

    private fun label(s:String)=TextView(this).apply {
        text=s; textSize=16f; setPadding(8,12,8,12);setTextIsSelectable(true);box.addView(this)
    }
    private fun button(title:String,parent:LinearLayout=box,action:()->Unit) {
        parent.addView(Button(this).apply {
            text=title;setOnClickListener { if(!busy) action() else toast("处理中，请稍候") }
        },if(parent===box) LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0,-2,1f))
    }
    private fun row()=LinearLayout(this).also { box.addView(it) }
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    private fun confirm(title:String,message:String,yes:()->Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消",null).setPositiveButton("确认"){_,_-> if(!busy) yes()}.show()
    }
    private fun reset() {
        turns="";quote="";heard="";reference.text="";transcript.text="";answer.text="";input.setText("")
        tts?.stop()
    }
    private fun applyProfile(data:Map<String,String>,choice:String) {
        reset()
        memory=data
        form.forEach { (k,v)->v.setText(data[k].orEmpty()) }
        mode.setSelection(modes.indexOf(choice).coerceAtLeast(0))
        prefs.edit().clear().apply { data.forEach { (k,v)->putString(k,v) } }.putString("mode",choice).apply()
        status.text="已更新本机配置。导入的任务和上下文需点「载入」才参与对话。"
    }
    private val open=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri->
        if(uri!=null) lifecycleScope.launch {
            busy=true
            val obj=runCatching { withContext(Dispatchers.IO) {
                val b=ByteArray(131073)
                val size=contentResolver.openInputStream(uri)!!.use {
                    var n=0
                    while(n<b.size){val r=it.read(b,n,b.size-n);if(r<=0)break;n+=r};n
                }
                require(size< b.size)
                JSONObject(String(b,0,size,Charsets.UTF_8)).let { j->
                    AgentPolicy.validate(j.opt("version"),j.opt("mode"),fields.keys.associateWith { j.opt(it) }) to j.getString("mode")
                }
            } }.getOrNull()
            busy=false
            if(obj==null) toast("配置无效，请选择不超过128 KiB 的 V1 JSON")
            else if(foreground) confirm("替换智能体配置？","仅导入可信 JSON。将覆盖本模块记忆并清空本轮，不改关系档案。"){
                applyProfile(obj.first,obj.second)
            }
        }
    }
    private val save=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){ uri->
        if(uri!=null) lifecycleScope.launch {
            val json=JSONObject(memory).put("version",1).put("mode",mode.selectedItem.toString()).toString(2)
            val ok=withContext(Dispatchers.IO){runCatching {
                contentResolver.openOutputStream(uri,"wt")!!.use { it.write(json.toByteArray()) }
            }.isSuccess}
            toast(if(ok)"已导出" else "导出失败")
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(24,100,24,120)
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        setContentView(ScrollView(this).apply { addView(box) })
        label("智能体   /   本机优先").textSize=24f
        mode=Spinner(this).apply {
            adapter=ArrayAdapter(this@AgentActivity,android.R.layout.simple_spinner_dropdown_item,modes)
            setSelection(modes.indexOf(prefs.getString("mode",modes.first())).coerceAtLeast(0))
            box.addView(this)
        }
        memory=fields.keys.associateWith { prefs.getString(it,"").orEmpty() }
        status=label("文字可直接输入。首次本地回答需加载模型。")
        reference=label("")
        val chat=intent.getStringExtra("snapshot").orEmpty()
        val person=intent.getStringExtra("person").orEmpty()
        val audio=intent.getStringExtra("heard").orEmpty()
        intent.replaceExtras(Bundle())
        if(chat.isNotBlank()) {
            reference.text="请核对 "+person.ifBlank{"未知联系人"}+" 的快照，未确认前不使用。"
            button("查看快照，确认后本机分析"){
                if(snapshotUsed){toast("快照已用，请从目标聊天重新进入");return@button}
                confirm("确认联系人与归属",person+"\n"+chat+"\n播放转写（来源未核实）："+audio.ifBlank{"未取得，可能被系统限制"}){
                    reset()
                    snapshotUsed=true
                    quote=chat
                    heard=audio
                    reference.text="本次快照 · "+person+"\n"+chat.takeLast(140)+"\n"+heard.takeLast(80)
                    mode.setSelection(modes.indexOf("分析"))
                    input.setText("分析最新内容并建议如何回复")
                    ask(false)
                }
            }
        } else label("要结合聊天，在目标会话展开悬浮框并开启识别，点智能体。播放语音需先授权截图识别与录音，点「转写播放语音」后播放。仅支持允许捕获的来源，不接入实时通话。")
        answer=label("")
        input=EditText(this).apply { hint="输入问题，或点下方说话";maxLines=6;box.addView(this) }
        val send=row()
        button("本地回答",send){ ask(false) }
        button("云端单次",send){ ask(true) }
        val mic=row()
        button("我来说",mic){ consent(false) }
        button("听外部声音",mic){ consent(true) }
        box.addView(Button(this).apply { text="停止收音 / 停播";setOnClickListener {recording.set(false);tts?.stop()} })
        speak=CheckBox(this).apply { text="有耳机时自动朗读本轮回答";box.addView(this) }
        val actions=row()
        button("复制回答",actions){
            if(answer.text.isNotBlank()){
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("回复",answer.text))
                toast("已复制，请审阅后自行发送")
            }
        }
        button("耳机朗读",actions){ readAloud() }
        button("新对话",actions){reset();status.text="已清空本轮"}
        transcript=label("")
        button("人格记忆 · 编辑、导入与导出"){editor.visibility=if(editor.visibility==View.GONE)View.VISIBLE else View.GONE}
        editor=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;box.addView(this);visibility=View.GONE }
        val parent=box
        box=editor
        label("本机独立保存。每行一条，删除文字后点保存。不会自动记录聊天。")
        fields.forEach { (k,title)->
            label(title)
            form[k]=EditText(this).apply { setText(memory[k]);maxLines=8;box.addView(this) }
        }
        button("保存配置并清空本轮"){applyProfile(form.mapValues { it.value.text.toString() },mode.selectedItem.toString())}
        button("载入已保存的上下文和任务"){reset();turns=memory["history"].orEmpty();transcript.text=turns;input.setText(memory["task"])}
        button("导入 V1 / V1.1 JSON"){open.launch(arrayOf("*/*"))}
        button("导出已保存配置"){ confirm("导出明文 JSON？","含个人记忆及导入字段，不含本轮。请选择私有本地目录。"){save.launch("agent.json")} }
        button("删除本模块全部记忆"){confirm("确定删除？","外部备份不受影响。"){applyProfile(fields.keys.associateWith { "" },modes.first())}}
        box=parent
        button("原长期记忆与沟通陪练"){startActivity(Intent(this,PersonalAgentActivity::class.java))}
        tts=TextToSpeech(this){ result->
            if(result==TextToSpeech.SUCCESS) runCatching {
                val voice=tts?.voices?.firstOrNull{it.locale.language=="zh" && !it.isNetworkConnectionRequired}
                ready=voice!=null && tts?.setVoice(voice)==TextToSpeech.SUCCESS &&
                    tts?.setAudioAttributes(audioAttrs)==TextToSpeech.SUCCESS
            }
        }
    }

    private fun consent(external:Boolean) {
        confirm(if(external)"外部声音 · 请先取得对方同意" else "本人语音 · 仅在安静环境使用",
            "本次使用麦克风，最长30秒，可随时停止。离线转写，不保存录音。"+
            if(external)"我已取得同意。转写将标为未知来源，自动本地分析。" else "识别后自动本地回答。"){
            if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.RECORD_AUDIO)
            else listen(external)
        }
    }
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        status.text=if(it)"已授权，请再点一次选择收音来源。" else "无录音权限，仍可文字对话。"
    }
    private fun listen(external:Boolean) {
        busy=true
        tts?.stop()
        recording.set(true)
        val id=++generation
        val draft=input.text.toString()
        status.text="Vosk 准备收音，离开页面即停止"
        input.isEnabled=false
        lifecycleScope.launch {
            val words=runCatching {
                LocalVoiceTranscriber.microphone(this@AgentActivity,{recording.get()}) { part->
                    runOnUiThread { if(id==generation && recording.get()) {
                        status.text=if(external)"正在听外部声音" else "正在听本人语音"
                        input.setText(part)
                    }}
                }
            }
            recording.set(false)
            busy=false
            input.isEnabled=true
            input.setText(draft)
            if(id!=generation || !foreground){status.text="已停止收音";return@launch}
            val text=words.getOrNull().orEmpty()
            if(text.isBlank()) {
                status.text=if(words.isFailure)"麦克风或离线语音模型不可用，请打字。" else "未听清，请重试或打字。"
                return@launch
            }
            if(external) {
                heard=text
                reference.text="外部转写（归属未确认）："+text
                input.setText("分析外部声音的内容并给自然回复建议")
            } else input.setText(text)
            ask(false)
        }
    }
    private val devices=object:AudioDeviceCallback(){
        override fun onAudioDevicesRemoved(removed:Array<out AudioDeviceInfo>){tts?.stop()}
    }
    private fun readAloud() {
        if(answer.text.isBlank()) return
        val manager=getSystemService(AudioManager::class.java)
        val headset=runCatching {
            val routes=if(android.os.Build.VERSION.SDK_INT>=33) manager.getAudioDevicesForAttributes(audioAttrs)
                else manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            val types=setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_BLE_HEADSET)
            if(android.os.Build.VERSION.SDK_INT>=33) routes.isNotEmpty() && routes.all { it.type in types }
            else routes.any { it.type in types }
        }.getOrDefault(false)
        if(!headset) {toast("未检测到耳机，已跳过朗读");return}
        if(!ready || tts?.speak(answer.text.take(3500).toString(),TextToSpeech.QUEUE_FLUSH,null,"agent")!=TextToSpeech.SUCCESS)
            toast("请安装并启用本机离线中文语音")
    }
    override fun onResume(){
        super.onResume();foreground=true
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devices,null)
    }
    override fun onPause(){
        foreground=false;generation++;recording.set(false);tts?.stop()
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
        super.onPause()
    }
    override fun onDestroy(){tts?.shutdown();super.onDestroy()}

    private fun ask(cloud:Boolean) {
        val task=input.text.toString().trim()
        if(task.isEmpty()){toast("请输入问题");return}
        if(task.length>if(cloud)4000 else 350){toast("本轮过长，本地限350字，云端限4000字");return}
        val material=if(heard.isBlank()) quote else
            quote.takeLast(if(cloud) 3000 else 80)+"\n未知来源转写："+heard.takeLast(if(cloud) 800 else 55)
        val prompt=AgentPolicy.prompt(mode.selectedItem.toString(),memory,material,turns,task,!cloud)
        fun runOnce(){
            busy=true;input.isEnabled=false;mode.isEnabled=false
            answer.text=""
            status.text=if(cloud)"DeepSeek 单次请求中" else "加载本地模型并生成中…"
            val id=++generation
            lifecycleScope.launch {
                try {
                    val result=if(cloud) withContext(Dispatchers.IO){remote(prompt)} else {
                        if(!LocalModelRuntime.isReady) {
                            val file=BundledModelInstaller.prepare(applicationContext) ?: error("offline")
                            LocalModelRuntime.load(applicationContext,file)
                        }
                        check(LocalModelRuntime.isReady)
                        LocalModelRuntime.agent(prompt)
                    }
                    check(result.isNotBlank())
                    answer.text=result
                    turns=(turns+"\n我："+task+"\n助手："+result).takeLast(6000)
                    transcript.text=turns
                    input.setText("")
                    status.text=if(cloud)"云端回答 · 请核实" else "本地回答 · 仅参考部分记忆与最近上下文，请核实"
                    if(speak.isChecked && foreground && id==generation) readAloud()
                } catch(e:CancellationException){throw e}
                catch(e:Exception){
                    status.text=if(cloud)"请求失败，请检查联网、模型权限、密钥和今日限额。未自动重试。"
                        else "本地生成失败，请在原设置检查模型、空间和内存，或缩短问题。未联网。"
                } finally {busy=false;input.isEnabled=true;mode.isEnabled=true}
            }
        }
        if(!cloud)runOnce()
        else if(!DeepSeekSettings.hasKey(this))
            toast("请先在 DeepSeek 设置保存密钥，不必开启读屏云分析")
        else confirm("仅本次授权 DeepSeek？","与原读屏开关独立。将联网提交下列文字，可能含记忆与第三方信息。确认已获同意，按服务商计费，尝试计入当日额度。不会上传原音频。\n\n"+prompt){runOnce()}
    }
    private fun remote(prompt:String):String {
        val key=requireNotNull(DeepSeekSettings.read(this))
        val db=Cards.db(this)
        synchronized(db){
            val k="calls."+Cards.day()
            val used=db.getInt(k,0)
            check(used<db.getInt("cap",10))
            check(db.edit().putInt(k,used+1).commit())
        }
        val c=URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.requestMethod="POST";c.connectTimeout=8000;c.readTimeout=35000;c.doOutput=true
            c.setRequestProperty("Authorization","Bearer $key")
            c.setRequestProperty("Content-Type","application/json")
            val messages=JSONArray().put(JSONObject().put("role","system").put("content",AgentPolicy.instruction))
                .put(JSONObject().put("role","user").put("content",prompt))
            val body=JSONObject().put("model","deepseek-flash").put("messages",messages)
                .put("max_tokens",900).put("thinking",JSONObject().put("type","disabled")).toString().toByteArray()
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            check(c.responseCode==200)
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
        } finally {c.disconnect()}
    }
}
