package com.suncli.groksocial

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.core.FeatureModule
import com.suncli.groksocial.core.FeatureRegistry
import com.suncli.groksocial.overlay.OverlayService
import org.json.JSONArray
import org.json.JSONObject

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
    override val description = "对话建议与社交表达辅助"
}
private class HistoryFeature : FeatureModule {
    override val id = "history"
    override val displayName = "本地聊天记录"
    override val description = "查看和清理保存在本机的历史记录"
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
    var input by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(loadMessages(prefs)) }
    var showHistory by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("本地模式 · 尚未连接 AI 服务") }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("Grok Social", style = MaterialTheme.typography.headlineMedium)
                    Text("你的社交表达与沟通辅助助手", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    Card(shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("项目状态", style = MaterialTheme.typography.titleMedium)
                            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("功能采用模块化注册，后续可独立增加新模块。")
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
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"))
                            )
                            status = "请在系统页面允许显示在其他应用上层"
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("启用悬浮助手")
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("对话", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Text(if (showHistory) "隐藏记录" else "查看记录")
                        }
                    }
                }
                if (showHistory) {
                    item {
                        OutlinedButton(onClick = {
                            messages = emptyList()
                            prefs.edit().remove("messages").apply()
                        }) { Text("清空本地记录") }
                    }
                    items(messages) { message ->
                        Card {
                            Column(Modifier.padding(12.dp)) {
                                Text(if (message.role == "user") "我" else "助手",
                                    style = MaterialTheme.typography.labelMedium)
                                Text(message.text)
                            }
                        }
                    }
                } else {
                    items(messages.takeLast(8)) { message ->
                        Card {
                            Column(Modifier.padding(12.dp)) {
                                Text(if (message.role == "user") "我" else "助手",
                                    style = MaterialTheme.typography.labelMedium)
                                Text(message.text)
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("输入你想表达的内容") },
                        minLines = 2
                    )
                    Button(
                        onClick = {
                            val value = input.trim()
                            if (value.isNotEmpty()) {
                                val updated = messages + ChatMessage("user", value, System.currentTimeMillis()) +
                                    ChatMessage("assistant",
                                        "我已收到你的内容。当前版本运行在本地演示模式，尚未连接真实 AI 服务；后续可接入你选择的 AI 提供商。",
                                        System.currentTimeMillis())
                                messages = updated.takeLast(100)
                                saveMessages(prefs, messages)
                                input = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = input.isNotBlank()
                    ) { Text("发送") }
                    Text("隐私说明：聊天记录保存在本机；当前版本不会将屏幕文字或聊天内容上传。")
                }
            }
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