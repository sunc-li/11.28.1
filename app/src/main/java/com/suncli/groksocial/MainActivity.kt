package com.suncli.groksocial

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.overlay.OverlayService
import kotlinx.coroutines.launch\nimport kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GrokSocialApp() }
    }

    override fun onResume() {
        super.onResume()
    }
}

@Composable
private fun GrokSocialApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var modelReady by remember { mutableStateOf(LocalAiEngine.isModelReady(context)) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf(if (modelReady) "本地 AI 已就绪" else "首次使用需要下载约 332 MB 的本地模型") }
    var analysis by remember { mutableStateOf("") }
    var screenText by remember { mutableStateOf("") }

    fun refreshLocalData() {
        val prefs = context.getSharedPreferences("local_screen_context", 0)
        analysis = prefs.getString("latest_analysis", "").orEmpty()
        screenText = prefs.getString("latest_text", "").orEmpty()
    }

    LaunchedEffect(Unit) {\n        while (true) {\n            refreshLocalData()\n            delay(1200)\n        }\n    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Grok Social", style = MaterialTheme.typography.headlineMedium)
                Text("悬浮式实时聊天分析助手", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("本地 AI 引擎", style = MaterialTheme.typography.titleLarge)
                        Text(if (modelReady) "模型已下载，分析在本机完成，无需 API Key。" else "尚未下载本地模型。下载完成后即可离线分析聊天内容。")
                        if (downloading) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text("模型下载中：${(progress * 100).toInt()}%")
                        }
                        Button(
                            onClick = {
                                if (!downloading && !modelReady) {
                                    downloading = true
                                    status = "正在下载本地 AI 模型…"
                                    scope.launch {
                                        runCatching {
                                            LocalAiEngine.ensureModel(context) { downloaded, total ->
                                                if (total > 0) scope.launch { progress = (downloaded.toFloat() / total).coerceIn(0f, 1f) }
                                            }
                                        }.onSuccess {
                                            modelReady = true
                                            progress = 1f
                                            status = "本地 AI 模型准备完成"
                                        }.onFailure {
                                            status = "模型下载失败：${it.message ?: "请检查网络后重试"}"
                                        }
                                        downloading = false
                                    }
                                }
                            },
                            enabled = !downloading && !modelReady,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (modelReady) "本地 AI 已准备好" else if (downloading) "正在下载…" else "下载并准备本地 AI") }
                        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("启用实时悬浮助手", style = MaterialTheme.typography.titleLarge)
                        Text("请分别允许读取聊天界面文字和显示悬浮窗。Android 系统会要求你亲自在系统设置中确认。")
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, modifier = Modifier.fillMaxWidth()) { Text("1. 开启屏幕文字识别权限") }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, modifier = Modifier.fillMaxWidth()) { Text("2. 允许显示在其他应用上层") }
                        Button(
                            onClick = {
                                when {
                                    !modelReady -> status = "请先完成本地 AI 模型下载"
                                    !Settings.canDrawOverlays(context) -> status = "请先允许显示在其他应用上层"
                                    !isScreenReaderEnabled(context) -> {
                                        status = "请先在无障碍设置中启用 Grok Social 屏幕文字辅助"
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                    else -> {
                                        context.startService(Intent(context, OverlayService::class.java))
                                        status = "悬浮助手已启动，正在等待聊天消息"
                                    }
                                }
                            },
                            enabled = modelReady,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("3. 启动悬浮实时助手") }
                        OutlinedButton(
                            onClick = { context.stopService(Intent(context, OverlayService::class.java)); status = "悬浮助手已停止" },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("停止悬浮助手") }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("实时分析建议", style = MaterialTheme.typography.titleLarge)
                            OutlinedButton(onClick = { refreshLocalData() }) { Text("刷新") }
                        }
                        Text(analysis.ifBlank { "尚未收到分析结果。打开聊天界面并确保无障碍服务已启用。" })
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("最近识别的屏幕文字", style = MaterialTheme.typography.titleMedium)
                        Text(screenText.ifBlank { "尚未识别到文字。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = {
                            context.getSharedPreferences("local_screen_context", 0).edit().clear().apply()
                            analysis = ""
                            screenText = ""
                        }) { Text("清除本机屏幕内容") }
                    }
                }

                Text(
                    "隐私说明：屏幕文字和分析结果仅保存在本机；模型推理在本机完成，不需要配置外部 AI 服务。无障碍和悬浮窗权限由你在 Android 系统设置中主动开启。某些聊天应用可能不向无障碍服务开放消息文字。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun isScreenReaderEnabled(context: android.content.Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    val component = ComponentName(context, ScreenReaderService::class.java).flattenToString()
    return enabled.split(':').any { it.equals(component, ignoreCase = true) }
}
