package com.suncli.groksocial

import com.suncli.groksocial.v2.livePrefs
import com.suncli.groksocial.v2.Cards
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.suncli.groksocial.ai.RelationshipJournal
import com.suncli.groksocial.ai.RelationshipProfile
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.LocalVoiceTranscriber
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch
import java.util.Locale

class RelationshipCoachActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fromOverlay = intent?.getBooleanExtra(EXTRA_CURRENT_CHAT, false) == true
        val detected = if (fromOverlay) intent?.getStringExtra(EXTRA_CONTACT).orEmpty() else ""
        val snapshot = if (fromOverlay) intent?.getStringExtra(EXTRA_SNAPSHOT).orEmpty() else ""
        setContent { RelationshipCoachScreen(fromOverlay, detected, snapshot) }
    }

    companion object {
        const val EXTRA_CURRENT_CHAT = "coach_current_chat"
        const val EXTRA_CONTACT = "coach_contact"
        const val EXTRA_SNAPSHOT = "coach_snapshot"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelationshipCoachScreen(fromOverlay: Boolean = false, initialContact: String = "", initialSnapshot: String = "") {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(if (fromOverlay) RelationshipProfile.loadForContact(context, initialContact) else RelationshipProfile.load(context)) }
    var contactInput by remember { mutableStateOf(profile.contactName) }
    var activeContact by remember { mutableStateOf(profile.contactName) }
    var draft by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(RelationshipJournal.messages(context, activeContact)) }
    var journalSummary by remember { mutableStateOf(RelationshipJournal.summary(context, activeContact)) }
    var listening by remember { mutableStateOf(false) }
    val micEpoch = remember { java.util.concurrent.atomic.AtomicLong() }
    val bundledMic = remember { AtomicBoolean(false) }
    var voiceSession by remember { mutableStateOf(false) }
    var speechStatus by remember { mutableStateOf("语音对话已就绪") }
    var liveReply by remember { mutableStateOf("") }
    var speechReady by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var adviceMode by remember { mutableStateOf(fromOverlay) }
    var adviceHistory by remember { mutableStateOf(emptyList<RelationshipJournal.Message>()) }
    var responding by remember { mutableStateOf(false) }
    var speakingText by remember { mutableStateOf("") }
    val coroutineScope = rememberCoroutineScope()

    fun respondToUser(text: String, speak: Boolean) {
        if (text.isBlank() || responding) return
        responding = true
        speechStatus = "军师正在分析…"
        val mode = adviceMode
        val contact = activeContact
        if (mode) adviceHistory = adviceHistory + RelationshipJournal.Message("user", text, System.currentTimeMillis())
        coroutineScope.launch {
            try {
                val answer = if (mode) {
                    val prefs = context.livePrefs()
                    val sameContact = Cards.bound.isNotBlank() && Cards.bound == contact
                    val snapshot = if (fromOverlay && contact == initialContact) initialSnapshot
                        else if (sameContact && contact.isNotBlank()) prefs.getString("latest_text", "").orEmpty() else ""
                    LocalAiEngine.answerCoachQuestion(context, snapshot, text, contact)
                } else RelationshipJournal.respond(context, contact, text)
                if (mode) adviceHistory = adviceHistory + RelationshipJournal.Message("assistant", answer, System.currentTimeMillis())
                else {
                    history = RelationshipJournal.messages(context, contact)
                    journalSummary = RelationshipJournal.summary(context, contact)
                }
                speakingText = answer
                liveReply = ""
                speechStatus = if (speak && speechReady && voiceSession) "军师正在语音回复…" else "文字回复已生成"
                if (speak && speechReady && voiceSession) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, Bundle(), "coach_reply")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                speechStatus = "军师回复失败：${error.message ?: "未知错误"}，可重新尝试"
            } finally {
                responding = false
            }
        }
    }

    val startRecognition: () -> Unit = start@{
        if(!voiceSession || responding || !bundledMic.compareAndSet(false,true))return@start
        val session = micEpoch.incrementAndGet()
        tts?.stop()
        listening=true
        speechStatus="正在准备内置中文语音识别，识别到停顿后会回复…"
        coroutineScope.launch {
            try {
                val spoken = LocalVoiceTranscriber.microphone(context,{bundledMic.get() && session == micEpoch.get()}) { partial ->
                    coroutineScope.launch { if(bundledMic.get() && session == micEpoch.get()) {
                        speechStatus=if(partial.isBlank())"正在聆听…"else"正在本机识别…"
                        if(partial.isNotBlank())draft=partial
                    } }
                }
                if (session != micEpoch.get()) return@launch
                bundledMic.set(false);listening=false
                if(voiceSession && spoken.isNotBlank()) {
                    draft="";respondToUser(spoken,speak=true)
                }else speechStatus=if(voiceSession)"没有听清，点击继续聆听。"else"语音会话已结束"
            }catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
            catch(_:Throwable){if(session == micEpoch.get()) speechStatus="内置语音识别暂不可用，请输入文字；没有上传录音。"}
            finally{if(session == micEpoch.get()){bundledMic.set(false);listening=false}}
        }
    }

    val latestStartRecognition by rememberUpdatedState(startRecognition)

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecognition() else speechStatus = "未获得麦克风权限，语音功能无法启动"
    }

    DisposableEffect(context) {
        val engine = TextToSpeech(context) { status ->
            speechReady = false
            if (status == TextToSpeech.SUCCESS) {
                val offline = tts?.voices?.firstOrNull { it.locale.language == Locale.CHINESE.language && !it.isNetworkConnectionRequired }
                if (offline != null) speechReady = tts?.setVoice(offline) == TextToSpeech.SUCCESS
            }
        }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                (context as? ComponentActivity)?.runOnUiThread { liveReply = "" }
            }
            override fun onDone(utteranceId: String?) {
                (context as? ComponentActivity)?.runOnUiThread {
                    liveReply = speakingText
                    speechStatus = "语音回复完成"
                    if (voiceSession) latestStartRecognition()
                }
            }
            override fun onError(utteranceId: String?) {
                (context as? ComponentActivity)?.runOnUiThread { speechStatus = "语音播报失败，可阅读屏幕文字" }
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                (context as? ComponentActivity)?.runOnUiThread {
                    liveReply = speakingText.take(end.coerceIn(0, speakingText.length))
                }
            }
        })
        onDispose {
            bundledMic.set(false)
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            engine.stop()
            engine.shutdown()
            tts = null
        }
    }

    LaunchedEffect(Unit) {
        if (activeContact.isNotBlank() && !adviceMode) RelationshipJournal.start(context, activeContact)
        history = RelationshipJournal.messages(context, activeContact)
        journalSummary = RelationshipJournal.summary(context, activeContact)
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = {
            TopAppBar(title = { Text("军师对话 · 关系档案") },
                navigationIcon = { TextButton(onClick = { (context as? RelationshipCoachActivity)?.finish() }) { Text("返回") } })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(contactInput, { contactInput = it }, label = { Text("联系人昵称") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (contactInput.isNotBlank()) {
                            profile = RelationshipProfile.switchContact(context, profile, contactInput.trim())
                            activeContact = profile.contactName
                            contactInput = activeContact
                            RelationshipJournal.start(context, activeContact)
                            history = RelationshipJournal.messages(context, activeContact)
                            journalSummary = RelationshipJournal.summary(context, activeContact)
                        }
                    }, enabled = contactInput.isNotBlank()) { Text("切换/新建档案") }
                    OutlinedButton(onClick = { journalSummary = RelationshipJournal.summary(context, activeContact) }) { Text("刷新档案") }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("长期关系档案", style = MaterialTheme.typography.titleMedium)
                        Text(journalSummary, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            RelationshipJournal.confirm(context, activeContact)
                            journalSummary = RelationshipJournal.summary(context, activeContact)
                        }, enabled = activeContact.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Text("我已核对以上资料，确认保存")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { adviceMode = true }, enabled = !responding && !voiceSession) { Text("问军师怎么聊") }
                    OutlinedButton(onClick = { adviceMode = false }, enabled = !responding && !voiceSession) { Text("汇报关系进度") }
                }
                Text(if (adviceMode) "根据当前明确识别的聊天，使用本机模型回答你的问题。本次问答不写入关系档案。"
                    else "你可以主动汇报进展；军师会逐步追问缺失资料并保存在本机。", style = MaterialTheme.typography.bodySmall)
                Text("语音优先设备端服务；若设备不支持，则使用系统语音服务，可能需要网络。", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(if (adviceMode) adviceHistory else history) { message ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                            containerColor = if (message.role == "user") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                        )) {
                            Column(Modifier.padding(12.dp)) {
                                Text(if (message.role == "user") "我" else "军师", style = MaterialTheme.typography.labelMedium)
                                Text(message.text)
                            }
                        }
                    }
                    if (liveReply.isNotBlank()) {
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("军师 · 正在语音回复", style = MaterialTheme.typography.labelMedium)
                                    Text(liveReply)
                                }
                            }
                        }
                    }
                }
                Text(speechStatus, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = {
                        if (voiceSession) {
                            voiceSession = false
                            micEpoch.incrementAndGet()
                            bundledMic.set(false)
                            listening = false
                            recognizer?.stopListening()
                            recognizer?.cancel()
                            tts?.stop()
                            speechStatus = "语音会话已结束"
                        } else {
                            voiceSession = true
                            // Only one explicit microphone session at a time.
                            context.stopService(Intent(context, com.suncli.groksocial.capture.LiveSpeechService::class.java))
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                startRecognition()
                            } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }, modifier = Modifier.weight(1f)) {
                        Text(if (voiceSession) "结束语音会话" else "🎙 开始语音通话")
                    }
                    OutlinedButton(onClick = {
                        tts?.stop()
                        liveReply = ""
                        speechStatus = "已停止语音播报"
                        if (voiceSession && !responding) startRecognition()
                    }) { Text("打断播报") }
                }
                if (voiceSession && !listening && !responding) OutlinedButton(onClick = { startRecognition() }, modifier = Modifier.fillMaxWidth()) { Text("继续聆听（本机）") }
                OutlinedTextField(draft, { draft = it }, label = { Text("也可以输入文字") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                Button(onClick = {
                    respondToUser(draft, speak = voiceSession)
                    draft = ""
                }, enabled = (adviceMode || activeContact.isNotBlank()) && draft.isNotBlank() && !responding, modifier = Modifier.fillMaxWidth()) {
                    Text(if (adviceMode) "发送问题" else "发送并保存关系进度")
                }
            }
        }
    }
}
