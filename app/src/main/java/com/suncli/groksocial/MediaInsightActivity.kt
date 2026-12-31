package com.suncli.groksocial

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.ai.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job

class MediaInsightActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val shared=if(intent.action==Intent.ACTION_SEND){
            @Suppress("DEPRECATION")
            if(Build.VERSION.SDK_INT>=33) intent.getParcelableExtra(Intent.EXTRA_STREAM,Uri::class.java)
            else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }else null
        setContent{MediaInsightScreen(shared,onBack={finish()})}
    }
}
@Composable
private fun MediaInsightScreen(initial:Uri?,onBack:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var selected by remember{mutableStateOf(initial?.takeIf { it.scheme=="content" })}
    var evidence by remember{mutableStateOf<MediaEvidence?>(null)}
    var transcript by remember{mutableStateOf("")}
    var question by remember{mutableStateOf("我应该怎么自然回应这个内容？")}
    var answer by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("选择你有权处理的图片、表情包、视频片段或语音文件。只在设备端处理。")}
    var working by remember{mutableStateOf(false)}
    var job by remember{mutableStateOf<Job?>(null)}
    var progress by remember{mutableStateOf("")}
    var lesson by remember{mutableStateOf("")}
    var lessonTitle by remember{mutableStateOf("沟通学习笔记")}
    var cloudConfirm by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null && uri.scheme=="content"){
            selected=uri;evidence=null;transcript="";answer="";lesson="";status="已选择，点击开始本机分析。"
        }
    }
    fun analyze(audioTrack:Boolean=false){
        val uri=selected ?: return
        val mime=context.contentResolver.getType(uri).orEmpty()
        if(!mime.startsWith("image/") && !mime.startsWith("video/") && !mime.startsWith("audio/")){
            status="未能确认媒体格式，请通过系统文件选择器选择支持的媒体。";return
        }
        if(working)return
        working=true;progress="";evidence=null;answer="";transcript="";lesson=""
        status="正在本机处理媒体…（不会联网或自动录音）"
        job=scope.launch{
            try{
                val result=when{
                    mime.startsWith("audio/") || audioTrack->LocalVoiceTranscriber.file(context,uri){partial->
                        if(partial.isNotBlank()) scope.launch{progress=partial}
                    }
                    mime.startsWith("video/")->LocalVisualInsight.video(context,uri)
                    else->LocalVisualInsight.image(context,uri)
                }
                evidence=result;transcript=result.visibleText
                status="本机处理完毕；识别内容可能有误，请先核对。"
            }catch(cancelled:CancellationException){ status="已取消。";throw cancelled }
            catch(error:Throwable){status="本机媒体分析失败：${error.message ?: "设备能力不可用"}"}
            finally{working=false;progress=""}
        }
    }
    fun ask(){
        val current=evidence ?: return
        if(working)return
        val corrected=current.copy(visibleText=transcript)
        answer=corrected.fallback();working=true
        job=scope.launch{
            try{
                if(LocalModelRuntime.isReady){
                    val prompt="你是中文沟通助手。用户主动选择了一份本机媒体。仅根据下面的文字和粗粒度候选类别帮助理解话题或起草一句自然的回复，别臆断人物情绪、身份、关系或图像梗；未知就明确。\n"+
                        corrected.promptData().take(520)+"\n用户的问题：${question.take(120)}\n给一个实际可用的回应和一个解释，最多120字。"
                    val result=withTimeoutOrNull(25_000L){LocalModelRuntime.generate(prompt,"media:${System.nanoTime()}")}?.trim().orEmpty()
                    if(result.isNotBlank())answer=result.take(300)
                    status=if(result.isNotBlank())"本地大模型建议已生成" else "本机基础建议（模型未返回）"
                }else status="本机模型未就绪，显示规则备用建议。"
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Throwable){status="本地推理未完成，显示规则备用建议。"}
            finally{working=false}
        }
    }
    fun extractLesson(){
        val current=evidence ?: return
        if(working)return
        if(transcript.isBlank()){status="只有图像类别，不足以提炼沟通方法。可以先转写视频音轨或手动补充文字。";return}
        if(!LocalModelRuntime.isReady){status="本地大模型未就绪，可自行整理并输入学习笔记。";return}
        working=true
        status="正在提炼可实践的沟通原则，待你确认。"
        job=scope.launch{
            try {
                val prompt="下面是用户提供的沟通学习材料文字。只提炼其中可实践的真诚表达、倾听、互相理解和尊重边界的原则；不要提炼操纵、欺骗、施压或套路。没有足够依据就说无法提炼。材料：" +
                    transcript.take(520)+"\n以2至3条简洁的自写笔记输出，不照搬原话。"
                lesson = withTimeoutOrNull(25_000L){LocalModelRuntime.generate(prompt,"lesson:${System.nanoTime()}")}?.trim()?.take(1000).orEmpty()
                status=if(lesson.isBlank())"没有得到可靠的学习笔记，可手动整理。"else"草稿生成；请核对编辑并确认保存。"
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Throwable){status="本地提炼失败，可手动整理。"}
            finally{working=false}
        }
    }
    fun cloudImage(){
        val uri=selected ?:return
        if(working)return
        working=true
        status="正在发送此次确认的单张图片到DeepSeek…（可能计费）"
        job=scope.launch {
            try{
                answer=CloudImageInsight.analyze(context,uri,question,true)
                status="本次云端视觉增强已返回；仅作建议，请核对。"
            }catch(cancelled:CancellationException){throw cancelled}
            catch(error:Throwable){status=error.message ?: "本次云端图像请求失败；保留本机结果。"}
            finally{working=false}
        }
    }
    MaterialTheme(colorScheme=darkColorScheme()){
        Scaffold{padding->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                OutlinedButton(onClick=onBack){Text("返回")}
                Text("图片、表情包与语音分析",style=MaterialTheme.typography.headlineMedium)
                ThinkingCloud(thinking=working,label=status)
                Text("图片使用本机 OCR 和有限类别模型，不识别人脸身份或判断好感。视频只取少量关键帧；语音文件使用内置中文模型，不需要系统语音服务。")
                Text(if(selected==null)"还未选择本机媒体" else "已选择本机媒体")
                Button(onClick={picker.launch(arrayOf("image/*","video/*","audio/*"))},enabled=!working,modifier=Modifier.fillMaxWidth()){Text("选择图片 / 视频 / 语音")}
                Button(onClick={analyze()},enabled=selected!=null&&!working,modifier=Modifier.fillMaxWidth()){Text("开始本机分析")}
                if(selected?.let{context.contentResolver.getType(it)?.startsWith("video/")}==true)
                    OutlinedButton(onClick={analyze(true)},enabled=!working,modifier=Modifier.fillMaxWidth()){Text("仅转写视频音轨（2分钟内）")}
                if(working)OutlinedButton(onClick={job?.cancel()}){Text("取消")}
                if(progress.isNotBlank())Text("实时转写：$progress")
                evidence?.let{ item->
                    Text("识别证据：${item.type}",style=MaterialTheme.typography.titleLarge)
                    if(item.labels.isNotEmpty())Text("候选类别：${item.labels.joinToString("、")}")
                    if(item.detail.isNotBlank())Text(item.detail)
                    OutlinedTextField(value=transcript,onValueChange={transcript=it.take(6000)},label={Text("识别到的文字（可校对）")},minLines=3,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(value=question,onValueChange={question=it.take(300)},label={Text("想问军师什么")},modifier=Modifier.fillMaxWidth())
                    Button(onClick={ask()},enabled=!working,modifier=Modifier.fillMaxWidth()){Text("军师基于这些内容给出建议")}
                    if(selected?.let{context.contentResolver.getType(it)?.startsWith("image/")}==true){
                        OutlinedButton(onClick={cloudConfirm=true},enabled=!working,modifier=Modifier.fillMaxWidth()){Text("可选：DeepSeek视觉增强（此次单独确认）")}
                    }
                    OutlinedButton(onClick={extractLesson()},enabled=!working&&transcript.isNotBlank(),modifier=Modifier.fillMaxWidth()){Text("提炼沟通学习要点")}
                    OutlinedTextField(value=lessonTitle,onValueChange={lessonTitle=it.take(80)},label={Text("学习笔记标题")},modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(value=lesson,onValueChange={lesson=it.take(3000)},label={Text("仅保存你确认的学习要点（不要存私人聊天）")},modifier=Modifier.fillMaxWidth(),minLines=2)
                    OutlinedButton(onClick={
                        runCatching{KnowledgeLibrary.addText(context,lessonTitle,lesson,"本人确认的本地媒体学习笔记")}
                            .onSuccess{status="学习笔记已保存在本机资料库（未修改模型权重），后续相关交流可参考。";lesson=""}
                            .onFailure{status=it.message ?: "学习笔记保存失败"}
                    },enabled=!working&&lesson.isNotBlank(),modifier=Modifier.fillMaxWidth()){Text("确认保存学习笔记") }
                }
                if(answer.isNotBlank()){
                    Text("根据当前证据给出的建议",style=MaterialTheme.typography.titleMedium)
                    Text(answer)
                    OutlinedButton(onClick={
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("媒体建议",answer))
                    }){Text("复制建议")}
                }
                Text("媒体文件不会自动归档、不会自动上传，语音转写不自动判断发送者或作为实际新消息。请本人核对后再使用。",color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if(cloudConfirm) AlertDialog(onDismissRequest={cloudConfirm=false},title={Text("发送这张图片到DeepSeek？")},text={Text("只会发送你本次选中的图片（缩放压缩，不带EXIF）和你输入的问题，可能计费；不会发送聊天历史、个人记忆或自动读屏内容。确保你有权分享此图片。")},confirmButton={TextButton(onClick={cloudConfirm=false;cloudImage()}){Text("仅此次同意")}},dismissButton={TextButton(onClick={cloudConfirm=false}){Text("继续本机模式")}})
    }
}
