package com.suncli.groksocial

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.ai.AiClient
import com.suncli.groksocial.core.FeatureModule
import com.suncli.groksocial.core.FeatureRegistry
import com.suncli.groksocial.overlay.OverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import android.util.Base64

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GrokSocialApp() }
    }
}

private data class ChatMessage(val role: String, val text: String, val time: Long)

private class AssistantFeature : FeatureModule {
    override val id = "assistant"
    override val displayName = "AI 对话助手"
    override val description = "AI 回复建议、表达润色与沟通练习"
}
private class HistoryFeature : FeatureModule {
    override val id = "history"
    override val displayName = "聊天记录管理"
    override val description = "查看、编辑和删除保存在本机的对话"
}
private class ScreenContextFeature : FeatureModule {
    override val id = "screen-context"
    override val displayName = "屏幕文字辅助"
    override val description = "用户主动授权后读取当前界面可访问文字"
}

@Composable
private fun GrokSocialApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("grok_social", 0) }
    val registry = remember {
        FeatureRegistry(listOf(AssistantFeature(), HistoryFeature(), ScreenContextFeature()))
    }
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var selectedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        selectedPhotoUri = uri
    }
    var messages by remember { mutableStateOf(loadMessages(prefs)) }
    var showHistory by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showContext by remember { mutableStateOf(false) }
    var endpoint by remember { mutableStateOf(AiClient.endpoint(context)) }
    var model by remember { mutableStateOf(AiClient.model(context)) }
    var apiKey by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(AiClient.isConfigured(context)) }
    var isLoading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(if (configured) "AI 服务已配置" else "请配置 AI 服务后开始真实对话") }
    var editTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var editText by remember { mutableStateOf("") }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text("Grok Social", style = MaterialTheme.typography.headlineMedium)
                    Text("社交表达 · 沟通建议 · 情境复盘", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("助手状态", style = MaterialTheme.typography.titleMedium)
                            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (configured) "已配置兼容 OpenAI Chat Completions 的 AI 服务" else "未配置 AI：请添加服务地址、模型名称和 API Key")
                            OutlinedButton(onClick = { showSettings = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("AI 服务设置")
                            }
                        }
                    }
                }
                item {
                    Text("功能模块", style = MaterialTheme.typography.titleLarge)
                    registry.all().forEach { feature ->
                        ListItem(
                            headlineContent = { Text(feature.displayName) },
                            supportingContent = { Text(feature.description) },
                            leadingContent = { Text("•") }
                        )
                    }
                }
                item {
                    Text("权限与隐私", style = MaterialTheme.typography.titleLarge)
                    Button(onClick = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("打开无障碍设置（由你主动开启）")
                    }
                    OutlinedButton(onClick = {
                        if (Settings.canDrawOverlays(context)) {
                            context.startService(Intent(context, OverlayService::class.java))
                            status = "悬浮助手已启动"
                        } else {
                            context.startActivity(Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ))
                            status = "请在系统页面允许显示在其他应用上层"
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("启用悬浮助手")
                    }
                    OutlinedButton(onClick = { showContext = !showContext }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showContext) "隐藏屏幕上下文" else "查看本机读取的屏幕文字")
                    }
                }
                if (showContext) {
                    item {
                        val screenPrefs = remember { context.getSharedPreferences("local_screen_context", 0) }
                        val screenText = screenPrefs.getString("latest_text", null)
                        Card {
                            Column(Modifier.padding(12.dp)) {
                                Text("仅本机保存的屏幕文字", style = MaterialTheme.typography.titleSmall)
                                Text(screenText ?: "尚无内容。请先在 Android 系统无障碍设置中主动启用服务。")
                                TextButton(onClick = {
                                    if (!screenText.isNullOrBlank()) {
                                        input = listOf(input, "以下是我选择提供的当前屏幕文字：", screenText)
                                            .filter { it.isNotBlank() }.joinToString("\n")
                                    }
                                }, enabled = !screenText.isNullOrBlank()) { Text("将屏幕文字加入输入框") }
                                TextButton(onClick = {
                                    screenPrefs.edit().clear().apply()
                                    showContext = false
                                }) { Text("清除屏幕文字") }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (showHistory) "历史记录" else "AI 对话", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Text(if (showHistory) "返回对话" else "管理记录")
                        }
                    }
                }
                if (showHistory) {
                    item {
                        OutlinedButton(onClick = {
                            messages = emptyList()
                            saveMessages(prefs, messages)
                        }, modifier = Modifier.fillMaxWidth()) { Text("清空全部记录") }
                    }
                }
                items(messages.takeLast(if (showHistory) 100 else 12), key = { it.time }) { message ->
                    Card {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (message.role == "user") "我" else "Grok Social",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                            Text(message.text)
                            if (showHistory && message.role == "user") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        editTarget = message
                                        editText = message.text
                                    }) { Text("编辑") }
                                    TextButton(onClick = {
                                        messages = messages.filterNot { it.time == message.time }
                                        saveMessages(prefs, messages)
                                    }) { Text("删除") }
                                }
                            }
                        }
                    }
                }
                if (!showHistory) {
                    item {
                        Text("快捷场景", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { input = "请分析下面这段对话的沟通氛围、双方可能的关注点，并给出尊重边界的回复建议：" }) { Text("对话复盘") }
                            OutlinedButton(onClick = { input = "请和我进行一次社交沟通模拟练习。你先扮演对方，每轮给我反馈：" }) { Text("模拟练习") }
                        }
                        OutlinedButton(onClick = { input = "请帮我把下面这段话改得自然、真诚、有礼貌，同时保留我的原意：" }) { Text("润色表达") }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { input = "请解读对方这段话可能传达的语气、情绪和关注点，说明判断依据，并避免把猜测当事实：" }) { Text("语气解读") }
                            OutlinedButton(onClick = { input = "请帮我构思一条自然、有个人特色、不刻意讨好或暴露隐私的社交动态：" }) { Text("动态建议") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { input = "请结合我们此前的对话，识别我在沟通中的习惯模式、优势和可能的盲点，给出具体练习建议：" }) { Text("行为模式") }
                            OutlinedButton(onClick = { input = "请为我制定一个循序渐进的社交沟通成长计划，包含本周目标、每日练习和复盘指标：" }) { Text("成长计划") }
                        }
                        OutlinedButton(onClick = { input = "请根据当前情境给出尊重双方边界的社交策略，列出可选做法、风险和最自然的一步：" }) { Text("社交策略") }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }, enabled = !isLoading) { Text("选择照片进行分析") }
                            if (selectedPhotoUri != null) {
                                Text("已选择照片", color = MaterialTheme.colorScheme.primary)
                                TextButton(onClick = { selectedPhotoUri = null }) { Text("移除") }
                            }
                        }
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("输入内容或描述社交情境") },
                            minLines = 3,
                            enabled = !isLoading
                        )
                        Button(
                            onClick = {
                                val value = input.trim().ifBlank {
                                    if (selectedPhotoUri != null) "请分析这张照片的构图、光线、表达效果，并给出自然、尊重隐私的建议。" else ""
                                }
                                if (value.isNotEmpty() && !isLoading) {
                                    if (!configured) {
                                        status = "请先配置 AI 服务和 API Key"
                                        showSettings = true
                                    } else {
                                        val prior = messages.toList()
                                        val photoToSend = selectedPhotoUri
                                        selectedPhotoUri = null
                                        messages = prior + ChatMessage("user", value + if (photoToSend != null) "\n[附带照片]" else "", System.currentTimeMillis())
                                        saveMessages(prefs, messages)
                                        input = ""
                                        isLoading = true
                                        status = "正在请求 AI…"
                                        scope.launch {
                                            val reply = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    val imageDataUrl = photoToSend?.let { uriToDataUrl(context, it) }
                                                    AiClient.complete(context, (prior + ChatMessage("user", value, System.currentTimeMillis()))
                                                        .takeLast(20).map { it.role to it.text }, imageDataUrl)
                                                }
                                            }
                                            isLoading = false
                                            if (reply.isSuccess) {
                                                messages = (messages + ChatMessage("assistant", reply.getOrThrow(), System.currentTimeMillis())).takeLast(100)
                                                saveMessages(prefs, messages)
                                                status = "AI 已回复"
                                            } else {
                                                val error = reply.exceptionOrNull()?.message ?: "未知错误"
                                                messages = (messages + ChatMessage("assistant", "请求失败：$error", System.currentTimeMillis())).takeLast(100)
                                                saveMessages(prefs, messages)
                                                status = "AI 请求失败，请检查网络、地址、模型和密钥"
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = (input.isNotBlank() || selectedPhotoUri != null) && !isLoading
                        ) { Text(if (isLoading) "正在思考…" else "发送给 AI") }
                    }
                }
                item {
                    Text(
                        "隐私：聊天记录和屏幕文字默认保存在本机。API Key 使用 Android Keystore 加密保存；发送消息时，所选内容会传给你配置的 AI 服务。屏幕读取与悬浮窗均需你在系统中主动授权。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("AI 服务配置") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(endpoint, { endpoint = it }, label = { Text("API 地址（HTTPS）") }, singleLine = true)
                        OutlinedTextField(model, { model = it }, label = { Text("模型名称") }, singleLine = true)
                        OutlinedTextField(
                            apiKey, { apiKey = it },
                            label = { Text(if (configured) "新 API Key（留空保持原密钥）" else "API Key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        Text("默认适配 xAI Grok。也可使用兼容 OpenAI Chat Completions 的 HTTPS 服务。请勿把密钥发给他人。")
                        if (configured) TextButton(onClick = {
                            AiClient.clearKey(context)
                            configured = false
                            status = "API Key 已从本机删除"
                        }) { Text("删除已保存的 API Key") }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        AiClient.saveConfig(context, endpoint, model, apiKey)
                        apiKey = ""
                        configured = AiClient.isConfigured(context)
                        status = if (configured) "AI 服务配置已保存" else "请填写 API Key"
                        showSettings = false
                    }) { Text("保存配置") }
                },
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("取消") } }
            )
        }
        editTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { editTarget = null },
                title = { Text("编辑用户消息") },
                text = { OutlinedTextField(editText, { editText = it }, modifier = Modifier.fillMaxWidth(), minLines = 3) },
                confirmButton = {
                    TextButton(onClick = {
                        messages = messages.map {
                            if (it.time == target.time) it.copy(text = editText.trim()) else it
                        }
                        saveMessages(prefs, messages)
                        editTarget = null
                    }, enabled = editText.isNotBlank()) { Text("保存") }
                },
                dismissButton = { TextButton(onClick = { editTarget = null }) { Text("取消") } }
            )
        }
    }
}

private fun loadMessages(prefs: android.content.SharedPreferences): List<ChatMessage> {
    val raw = prefs.getString("messages", null) ?: return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            ChatMessage(item.getString("role"), item.getString("text"), item.optLong("time"))
        }
    }.getOrDefault(emptyList())
}

private fun saveMessages(prefs: android.content.SharedPreferences, messages: List<ChatMessage>) {
    val array = JSONArray()
    messages.forEach { message ->
        array.put(JSONObject().put("role", message.role).put("text", message.text).put("time", message.time))
    }
    prefs.edit().putString("messages", array.toString()).apply()
}


private fun uriToDataUrl(context: android.content.Context, uri: Uri): String {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri).use { stream ->
        requireNotNull(stream) { "无法读取所选照片" }
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    var sample = 1
    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    val bitmap = resolver.openInputStream(uri).use { stream ->
        requireNotNull(stream) { "无法读取所选照片" }
        BitmapFactory.decodeStream(stream, null, options)
    } ?: error("照片格式无法识别")
    return try {
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)
        "data:image/jpeg;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    } finally {
        bitmap.recycle()
    }
}
