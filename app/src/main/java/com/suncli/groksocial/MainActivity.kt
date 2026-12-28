package com.suncli.groksocial

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.capture.ScreenOcrService
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.overlay.OverlayService
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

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
    var status by remember { mutableStateOf("本机规则分析已就绪（非大模型）") }
    var analysis by remember { mutableStateOf("") }
    var screenText by remember { mutableStateOf("") }
    var captureState by remember { mutableStateOf("尚未检测") }
    var ocrState by remember { mutableStateOf("尚未启动") }
    var overlayState by remember { mutableStateOf("尚未启动") }

    val projectionManager = remember {
        context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            val captureIntent = Intent(context, ScreenOcrService::class.java).apply {
                putExtra(ScreenOcrService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenOcrService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(captureIntent)
            else context.startService(captureIntent)
            status = "屏幕 OCR 已获系统授权，正在识别可见文字"
        } else {
            status = "你取消了屏幕捕获授权，OCR 未启动"
        }
    }

    fun refreshLocalData() {
        val prefs = context.getSharedPreferences("local_screen_context", 0)
        analysis = prefs.getString("latest_analysis", "").orEmpty()
        screenText = prefs.getString("latest_text", "").orEmpty()
        captureState = prefs.getString("capture_state", "无障碍服务尚未报告状态").orEmpty()
        ocrState = prefs.getString("ocr_state", "屏幕 OCR 尚未启动").orEmpty()
        overlayState = prefs.getString("overlay_state", "悬浮窗尚未启动").orEmpty()
    }

    LaunchedEffect(Unit) {
        while (true) {
            refreshLocalData()
            delay(1200)
        }
    }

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
                        Text("本机规则分析（非大模型）", style = MaterialTheme.typography.titleLarge)
                        Text("当前版本使用本机关键词规则给出基础提示，不是大语言模型；语音转写、字幕 OCR 和云端大模型尚未接入。")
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
                                            status = "离线基础分析已就绪"
                                        }.onFailure {
                                            status = "离线分析已就绪"
                                        }
                                        downloading = false
                                    }
                                }
                            },
                            enabled = !downloading && !modelReady,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("已就绪：无需下载模型") }
                        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("启用实时悬浮助手", style = MaterialTheme.typography.titleLarge)
                        Text("开启权限后，半透明分析面板会固定显示在其他应用上方的屏幕顶部；聊天画面仍可透过面板看见，面板外区域可以正常操作。")
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, modifier = Modifier.fillMaxWidth()) { Text("1. 开启屏幕文字识别权限") }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, modifier = Modifier.fillMaxWidth()) { Text("2. 允许显示在其他应用上层（必需）") }
                        Button(
                            onClick = {
                                when {
                                    !modelReady -> status = "本机规则分析尚未就绪"
                                    !Settings.canDrawOverlays(context) -> status = "请先允许显示在其他应用上层"
                                    !isScreenReaderEnabled(context) -> {
                                        status = "请先在无障碍设置中启用 Grok Social 屏幕文字辅助"
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                    else -> {
                                        val overlayIntent = Intent(context, OverlayService::class.java)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(overlayIntent)
                                        else context.startService(overlayIntent)
                                        status = "半透明顶部悬浮面板已启动。切换到聊天软件即可查看。"
                                    }
                                }
                            },
                            enabled = modelReady,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("3. 启动半透明顶部悬浮面板") }
                        OutlinedButton(
                            onClick = { context.stopService(Intent(context, OverlayService::class.java)); status = "悬浮助手已停止" },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("关闭悬浮面板") }
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("使用手册 · 必须开启的权限", style = MaterialTheme.typography.titleLarge)
                        Text("① 无障碍服务：进入系统设置 → 无障碍 → Grok Social → 开启，用于读取聊天应用开放的文字。")
                        Text("② 显示在其他应用上层：在系统弹窗中允许，用于把半透明分析面板显示在聊天界面上方。")
                        Text("③ 后台运行：若手机自动关闭悬浮窗，请在电池/后台管理中允许 Grok Social 后台运行。")
                        Text("屏幕 OCR：点上方授权按钮后，Android 会显示系统录屏授权提示和捕获指示；可随时停止。麦克风语音转写和内部播放音频转写尚未接入。")
                        Text("详细手册：仓库根目录 USER_MANUAL.md。")
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("实时分析建议", style = MaterialTheme.typography.titleLarge)
                            OutlinedButton(onClick = { refreshLocalData() }) { Text("刷新") }
                        }
                        Text("无障碍读取：$captureState", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("屏幕 OCR：$ocrState", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("悬浮窗：$overlayState", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    "隐私说明：屏幕文字和分析结果仅保存在本机；基础分析在本机完成，不需要配置外部 AI 服务。无障碍和悬浮窗权限由你在 Android 系统设置中主动开启。某些聊天应用可能不向无障碍服务开放消息文字。",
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
