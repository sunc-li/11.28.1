package com.suncli.groksocial

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
import java.util.Locale

class RelationshipCoachActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RelationshipCoachScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelationshipCoachScreen() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(RelationshipProfile.load(context)) }
    var contactInput by remember { mutableStateOf(profile.contactName) }
    var activeContact by remember { mutableStateOf(profile.contactName) }
    var draft by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(RelationshipJournal.messages(context, activeContact)) }
    var journalSummary by remember { mutableStateOf(RelationshipJournal.summary(context, activeContact)) }
    var listening by remember { mutableStateOf(false) }
    var voiceSession by remember { mutableStateOf(false) }
    var speechStatus by remember { mutableStateOf("语音对话已就绪") }
    var liveReply by remember { mutableStateOf("") }
    var speechReady by remember { mutableStateOf(false) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    val startRecognition = {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { listening = true; speechStatus = "正在聆听，你可以直接说话…" }
                override fun onBeginningOfSpeech() { speechStatus = "听到了，继续说…" }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false; speechStatus = "正在整理你的语音…" }
                override fun onError(error: Int) {
                    listening = false
                    speechStatus = "语音识别中断（$error），请再点语音按钮"
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) {
                        draft = spoken
                        val answer = RelationshipJournal.respond(context, activeContact, spoken)
                        history = RelationshipJournal.messages(context, activeContact)
                        journalSummary = RelationshipJournal.summary(context, activeContact)
                        liveReply = ""
                        speechStatus = "军师正在语音回复…"
                        tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, Bundle(), "coach_reply")
                    } else speechStatus = "没有识别到清晰语音，请再试一次"
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) draft = partial
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            runCatching { sr.startListening(intent) }
                .onFailure { listening = false; speechStatus = "无法启动语音识别：${it.message ?: "请检查系统语音服务"}" }
        } else speechStatus = "此设备没有可用的系统语音识别服务"
    }

    val latestStartRecognition by rememberUpdatedState(startRecognition)

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecognition() else speechStatus = "未获得麦克风权限，语音功能无法启动"
    }

    DisposableEffect(context) {
        val engine = TextToSpeech(context) { status ->
            speechReady = status == TextToSpeech.SUCCESS
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.SIMPLIFIED_CHINESE
            }
        }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                liveReply = ""
            }
            override fun onDone(utteranceId: String?) {
                liveReply = history.lastOrNull { it.role == "assistant" }?.text.orEmpty()
                speechStatus = "语音回复完成"
                if (voiceSession) (context as? ComponentActivity)?.runOnUiThread { latestStartRecognition() }
            }
            override fun onError(utteranceId: String?) {
                speechStatus = "语音播报失败，可阅读屏幕文字"
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val spoken = history.lastOrNull { it.role == "assistant" }?.text.orEmpty()
                liveReply = spoken.take(end.coerceAtMost(spoken.length))
            }
        })
        onDispose {
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            engine.stop()
            engine.shutdown()
            tts = null
        }
    }

    LaunchedEffect(Unit) {
        if (activeContact.isNotBlank()) RelationshipJournal.start(context, activeContact)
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
                Text("你可以主动汇报进展。军师会逐步追问缺失资料，并将你的回答保存在本机。", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(history) { message ->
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
                            listening = false
                            recognizer?.stopListening()
                            recognizer?.cancel()
                            tts?.stop()
                            speechStatus = "语音会话已结束"
                        } else {
                            voiceSession = true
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
                    }) { Text("停止播报") }
                }
                OutlinedTextField(draft, { draft = it }, label = { Text("也可以输入文字") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4)
                Button(onClick = {
                    val answer = RelationshipJournal.respond(context, activeContact, draft)
                    draft = ""
                    history = RelationshipJournal.messages(context, activeContact)
                    journalSummary = RelationshipJournal.summary(context, activeContact)
                    liveReply = ""
                    speechStatus = if (speechReady) "军师正在语音回复…" else "文字回复已生成；设备语音尚未就绪"
                    if (speechReady) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, Bundle(), "coach_reply")
                }, enabled = activeContact.isNotBlank() && draft.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text("发送并保存关系进度")
                }
            }
        }
    }
}
