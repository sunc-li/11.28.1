package com.suncli.groksocial
import com.suncli.groksocial.v2.*

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.provider.OpenableColumns
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.accessibility.ScreenCaptureGate
import com.suncli.groksocial.capture.ScreenOcrService
import com.suncli.groksocial.capture.LiveSpeechService
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.LocalModelRuntime
import com.suncli.groksocial.ai.BundledModelInstaller
import com.suncli.groksocial.ai.KnowledgeLibrary
import com.suncli.groksocial.ai.DeepSeekSettings
import com.suncli.groksocial.ai.DeepSeekUsage
import com.suncli.groksocial.ai.RelationshipProfile
import com.suncli.groksocial.ai.RelationshipRoadmap
import com.suncli.groksocial.overlay.OverlayService
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var requestScreenCapture by androidx.compose.runtime.mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestScreenCapture = intent?.action == ACTION_REQUEST_SCREEN_CAPTURE
        setContent { GrokSocialApp(requestScreenCapture) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestScreenCapture = intent.action == ACTION_REQUEST_SCREEN_CAPTURE
    }

    fun clearCaptureRequest() { requestScreenCapture = false }

    companion object {
        const val ACTION_REQUEST_SCREEN_CAPTURE = "com.suncli.groksocial.REQUEST_MANUAL_SCREEN_CAPTURE"
    }
}

@Composable
private fun GrokSocialApp(requestScreenCapture: Boolean = false) {
    val context = LocalContext.current
    var modelReady by remember { mutableStateOf(LocalAiEngine.isOfflineAnalyzerReady()) }
    var status by remember { mutableStateOf("本机规则分析已就绪（非大模型）") }
    var analysis by remember { mutableStateOf("") }
    var screenText by remember { mutableStateOf("") }
    var ocrText by remember { mutableStateOf("") }
    var captureState by remember { mutableStateOf("尚未检测") }
    var ocrState by remember { mutableStateOf("尚未启动") }
    var speechState by remember { mutableStateOf("尚未启动") }
    var overlayState by remember { mutableStateOf("尚未启动") }
    var deepSeekKeyInput by remember { mutableStateOf("") }
    var hasDeepSeekKey by remember { mutableStateOf(DeepSeekSettings.hasKey(context)) }
    var usageSnapshot by remember { mutableStateOf(DeepSeekUsage.snapshot(context)) }
    var cloudEnabled by remember { mutableStateOf(context.livePrefs().getBoolean("deepseek_enabled", false)) }
    var selectedSection by remember { mutableStateOf("home") }
    val runtimeSnapshot by LocalModelRuntime.state.collectAsState()
    var modelImportStatus by remember { mutableStateOf("正在检查内置离线模型；不联网、不需要 API Key") }
    var modelSetupInProgress by remember { mutableStateOf(false) }
    var showDeleteModelConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                modelImportStatus = "正在检查模型文件…"
                try {
                    val sourceMetadata = withContext(Dispatchers.IO) {
                        context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                            null, null, null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val name = cursor.getString(0).orEmpty()
                                val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                                val size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                                    cursor.getLong(sizeColumn)
                                } else null
                                name to size
                            } else null
                        } ?: (uri.lastPathSegment.orEmpty() to null)
                    }
                    val displayName = sourceMetadata.first
                    val expectedSize = sourceMetadata.second
                    require(displayName.endsWith(".litertlm", ignoreCase = true)) {
                        "请选择 .litertlm 格式的模型文件"
                    }
                    val destination = File(context.filesDir, "models/user-model.litertlm")
                    val temporary = File(context.filesDir, "models/user-model.litertlm.importing")
                    modelImportStatus = "正在准备导入；大模型文件较大，请保持应用运行…"
                    LocalModelRuntime.unload()
                    withContext(Dispatchers.IO) {
                        destination.parentFile?.mkdirs()
                        if (expectedSize != null && expectedSize > 0L) {
                            require((destination.parentFile?.usableSpace ?: 0L) >= expectedSize) {
                                "设备可用空间不足，模型文件需要 ${expectedSize / (1024 * 1024)} MB"
                            }
                        }
                        temporary.delete()
                        val input = requireNotNull(context.contentResolver.openInputStream(uri)) {
                            "无法读取所选文件"
                        }
                        input.use { source ->
                            temporary.outputStream().buffered().use { target ->
                                source.copyTo(target, 1024 * 1024)
                            }
                        }
                        require(temporary.isFile && temporary.length() > 0L) { "模型文件复制后为空" }
                        if (expectedSize != null && expectedSize > 0L) {
                            require(temporary.length() == expectedSize) { "模型文件复制不完整，原文件大小与导入大小不一致" }
                        }
                        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    BundledModelInstaller.setDisabled(context, false)
                    LocalModelRuntime.load(context, destination, useGpu = false)
                    modelImportStatus = LocalModelRuntime.state.value.message
                    ScreenReaderService.requestReanalysis()
                } catch (error: Exception) {
                    withContext(Dispatchers.IO) {
                        File(context.filesDir, "models/user-model.litertlm.importing").delete()
                    }
                    modelImportStatus = "模型导入失败：${error.message ?: "未知错误"}"
                }
            }
        }
    }

    val projectionManager = remember {
        context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }
    // Ask for explicit display consent because OCR follows physical display coordinates.
    fun displayCaptureIntent(): Intent =
        if (Build.VERSION.SDK_INT >= 34)
            projectionManager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else projectionManager.createScreenCaptureIntent()
    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val speechIntent = Intent(context, LiveSpeechService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(speechIntent)
            else context.startService(speechIntent)
            status = "麦克风权限已授予，实时语音识别已启动"
        } else status = "未授予麦克风权限，语音识别未启动"
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val launchedFromOverlay = requestScreenCapture
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            ScreenCaptureGate.enable()
            val captureIntent = Intent(context, ScreenOcrService::class.java).apply {
                putExtra(ScreenOcrService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenOcrService.EXTRA_RESULT_DATA, result.data)
            }
            context.livePrefs().edit()
                .putBoolean("manual_screen_recognition", true)
                .putBoolean("ocr_reauthorization_needed", false)
                .putString("ocr_state", "正在启动已授权的截图识别").apply()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(captureIntent)
            else context.startService(captureIntent)
            status = "屏幕 OCR 已获系统授权，正在持续识别；悬浮窗保持运行"
        } else {
            context.livePrefs().edit()
                .putBoolean("manual_screen_recognition", false)
                .putBoolean("ocr_reauthorization_needed", false)
                .putString("ocr_state", "你取消了截图授权，OCR 未启动").apply()
            status = "你取消了屏幕捕获授权，OCR 未启动"
        }
        (context as? MainActivity)?.clearCaptureRequest()
        if (launchedFromOverlay) (context as? MainActivity)?.finish()
    }

    LaunchedEffect(requestScreenCapture) {
        if (requestScreenCapture) screenCaptureLauncher.launch(displayCaptureIntent())
    }

    fun refreshLocalData() {
        usageSnapshot = DeepSeekUsage.snapshot(context)
        val prefs = context.livePrefs()
        analysis = prefs.getString("latest_analysis", "").orEmpty()
        screenText = prefs.getString("latest_text", "").orEmpty()
        ocrText = prefs.getString("latest_ocr_text", "").orEmpty()
        captureState = prefs.getString("capture_state", "无障碍服务尚未报告状态").orEmpty()
        ocrState = prefs.getString("ocr_state", "屏幕 OCR 尚未启动").orEmpty()
        speechState = prefs.getString("speech_state", "实时语音识别尚未启动").orEmpty()
        overlayState = prefs.getString("overlay_state", "悬浮窗尚未启动").orEmpty()
    }

    suspend fun loadPreferredModel() {
        if (modelSetupInProgress) return
        modelSetupInProgress = true
        try {
            val savedModel = File(context.filesDir, "models/user-model.litertlm")
            modelImportStatus = "正在本机准备离线大模型，不会下载或上传聊天内容…"
            val model = if (!BundledModelInstaller.isDisabled(context) && savedModel.isFile && savedModel.length() > 0L) savedModel
                else BundledModelInstaller.prepare(context)
            if (model != null) {
                LocalModelRuntime.load(context, model, useGpu = false)
                modelImportStatus = LocalModelRuntime.state.value.message
                ScreenReaderService.requestReanalysis()
            } else modelImportStatus = "离线规则分析可用；内置模型未安装或已停用，可手动重新启用或导入模型。"
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            modelImportStatus = "本机模型未能初始化：${error.message ?: "未知错误"}；规则分析仍可用。"
        } finally {
            modelSetupInProgress = false
        }
    }

    LaunchedEffect(Unit) {
        if (!requestScreenCapture && !BundledModelInstaller.isDisabled(context)) loadPreferredModel()
    }

    LaunchedEffect(Unit) {
        while (true) {
            refreshLocalData()
            delay(1200)
        }
    }

    if (showDeleteModelConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteModelConfirm = false },
            title = { Text("删除本地模型文件？") },
            text = { Text("将卸载模型，删除已复制的私有模型文件，并停止自动装载；APK 内的内置模型可再次手动启用。离线规则分析始终保留。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteModelConfirm = false
                    scope.launch {
                        runCatching {
                            BundledModelInstaller.setDisabled(context, true)
                            LocalModelRuntime.unload()
                            withContext(Dispatchers.IO) {
                                val file = File(context.filesDir, "models/user-model.litertlm")
                                if (file.exists()) require(file.delete()) { "无法删除模型文件" }
                                File(context.filesDir, "models/user-model.litertlm.importing").delete()
                                val bundled = BundledModelInstaller.defaultFile(context)
                                if (bundled.exists()) require(bundled.delete()) { "无法删除内置模型的私有副本" }
                            }
                        }.onSuccess {
                            modelImportStatus = "本地模型文件已删除；离线规则分析仍可使用"
                        }.onFailure {
                            modelImportStatus = "删除失败：${it.message ?: "未知错误"}"
                        }
                    }
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteModelConfirm = false }) { Text("取消") }
            }
        )
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("恋语军师 · Grok Social", style = MaterialTheme.typography.headlineMedium)
                ThinkingCloud(thinking = runtimeSnapshot.status == LocalModelRuntime.Status.GENERATING || runtimeSnapshot.status == LocalModelRuntime.Status.LOADING, label = runtimeSnapshot.message)
                Text("悬浮式实时聊天分析助手", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("home" to "首页", "floating" to "悬浮", "cloud" to "DeepSeek").forEach { item ->
                        OutlinedButton(onClick = { selectedSection = item.first }, modifier = Modifier.weight(1f)) { Text(item.second) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("profile" to "人设档案", "knowledge" to "学习资料", "status" to "识别状态").forEach { item ->
                        OutlinedButton(onClick = { selectedSection = item.first }, modifier = Modifier.weight(1f)) { Text(item.second) }
                    }
                }

                when (selectedSection) {
                    "home" -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("今天想怎么聊？", style = MaterialTheme.typography.titleLarge)
                                Button(onClick = { context.startActivity(Intent(context, StudioActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("恋语工作台 · 对象 / 尺度 / 粘贴练习 / 诊断") }
                                OutlinedButton(onClick = { context.startActivity(Intent(context, ChatImageActivity::class.java)) },modifier=Modifier.fillMaxWidth()){Text("从相册识别聊天截图")}
                                Text("悬浮读屏默认本机分析。智能体页面可独立确认单次云请求。悬浮读屏中，只有你主动开启 DeepSeek 云端分析，且聊天输入框聚焦、系统键盘显示时，才会发送上下文。浏览屏幕、切换页面和闲置等待不会触发云端请求。")
                                Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick = { selectedSection = "floating" }, modifier = Modifier.fillMaxWidth()) { Text("悬浮助手与权限设置") }
                                Button(onClick = { selectedSection = "cloud" }, modifier = Modifier.fillMaxWidth()) { Text("DeepSeek 模型与费用控制") }
                                Button(onClick = { context.startActivity(Intent(context, AgentActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("我的智能体 · 对话与记忆") }
                                 OutlinedButton(onClick = { context.startActivity(Intent(context, ChatHistoryActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("聊天历史与互动复盘") }
                                 OutlinedButton(onClick = { context.startActivity(Intent(context, MediaInsightActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("图片、表情包和语音文件分析") }
                                 OutlinedButton(onClick = { context.startActivity(Intent(context, DataBackupActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("完整资料备份与恢复") }
                                 OutlinedButton(onClick = { context.startActivity(Intent(context, PersonalAgentActivity::class.java).putExtra("practice", true)) }, modifier = Modifier.fillMaxWidth()) { Text("情感沟通陪练") }
                                 Button(onClick = { selectedSection = "profile" }, modifier = Modifier.fillMaxWidth()) { Text("人设、联系人档案与军师对话") }
                                Button(onClick = { selectedSection = "status" }, modifier = Modifier.fillMaxWidth()) { Text("识别状态与本机内容") }
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("本机离线军师", style = MaterialTheme.typography.titleMedium)
                                Text("完整版内置 Qwen3 0.6B 四位量化模型，首次启动自动在本机准备并优先推理，无需联网下载或 API Key。若初始化失败，明确降级为规则分析；也可导入更强的兼容 .litertlm 模型。")
                                Text("大模型文件需要额外占用设备存储空间；导入时会复制到应用私有目录。建议预留足够空间。")
                                Text("模型状态：${runtimeSnapshot.message}")
                                Text("运行后端：${runtimeSnapshot.backend}")
                                if (runtimeSnapshot.totalMemoryMb > 0L) {
                                    Text("设备内存：可用 ${runtimeSnapshot.availableMemoryMb} MB / 总计 ${runtimeSnapshot.totalMemoryMb} MB")
                                }
                                if (runtimeSnapshot.lastLoadDurationMs > 0L) {
                                    Text("模型加载耗时：${runtimeSnapshot.lastLoadDurationMs} ms")
                                }
                                if (runtimeSnapshot.lastGenerationDurationMs > 0L) {
                                    Text("最近推理：首段延迟 ${runtimeSnapshot.firstTokenLatencyMs} ms · 总耗时 ${runtimeSnapshot.lastGenerationDurationMs} ms · 输出片段 ${runtimeSnapshot.generatedChunks}")
                                }
                                Text(modelImportStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(
                                    onClick = { modelPicker.launch(arrayOf("*/*")) },
                                    enabled = !modelSetupInProgress && runtimeSnapshot.status != LocalModelRuntime.Status.LOADING,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("选择并导入更强的 .litertlm 模型") }
                                OutlinedButton(
                                    onClick = {
                                        BundledModelInstaller.setDisabled(context, false)
                                        scope.launch { loadPreferredModel() }
                                    },
                                    enabled = !modelSetupInProgress && runtimeSnapshot.status != LocalModelRuntime.Status.LOADING,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("加载本机离线大模型") }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            modelImportStatus = "正在卸载本地模型…"
                                            BundledModelInstaller.setDisabled(context, true)
                                            runCatching { LocalModelRuntime.unload() }
                                                .onSuccess { modelImportStatus = LocalModelRuntime.state.value.message }
                                                .onFailure { modelImportStatus = "卸载失败：${it.message}" }
                                        }
                                    },
                                    enabled = runtimeSnapshot.status == LocalModelRuntime.Status.READY ||
                                        runtimeSnapshot.status == LocalModelRuntime.Status.GENERATING,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("卸载本地大模型（保留文件）") }
                                OutlinedButton(
                                    onClick = { showDeleteModelConfirm = true },
                                    enabled = !modelSetupInProgress && (File(context.filesDir, "models/user-model.litertlm").exists() ||
                                        BundledModelInstaller.defaultFile(context).exists()),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("删除本地模型文件") }
                            }
                        }
                    }
                    "knowledge" -> {
                        KnowledgeLibraryCard()
                    }
                    "profile" -> {
                        RelationshipProfileCard()
                        OutlinedButton(onClick = { context.startActivity(Intent(context, PersonalAgentActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("打开我的智能体 · 个人长期记忆") }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("主动和军师对话", style = MaterialTheme.typography.titleLarge)
                                Text("主动汇报关系进度，建立并维护独立联系人档案。")
                                Button(onClick = { context.startActivity(Intent(context, RelationshipCoachActivity::class.java)) },
                                    modifier = Modifier.fillMaxWidth()) { Text("进入军师对话") }
                            }
                        }
                    }
                    "cloud" -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("DeepSeek 云端模型", style = MaterialTheme.typography.titleLarge)
                                Text("本机记录：已发起 ${usageSnapshot.attempts} 次 · 成功 ${usageSnapshot.successful} 次；API返回输入 ${usageSnapshot.inputTokens} / 输出 ${usageSnapshot.outputTokens} tokens · ${usageSnapshot.missingUsage} 次未返回用量。具体费用以DeepSeek账单为准。")
                                Text("选图后可单独确认云端视觉增强；默认不发送图片，不自动重试或上传历史记忆。")
                                Text("云端开关开启后，也只有输入框聚焦且键盘显示时才允许发送聊天上下文。屏幕轮询、OCR轮询、闲置等待和切换页面不会触发云端请求。相同上下文会去重，并有至少 8 秒请求间隔。")
                                OutlinedTextField(
                                    value = deepSeekKeyInput, onValueChange = { deepSeekKeyInput = it },
                                    label = { Text("DeepSeek API Key") },
                                    placeholder = { Text(if (hasDeepSeekKey) "已保存密钥；输入新密钥可替换" else "粘贴你自己的 API Key") },
                                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(onClick = {
                                    runCatching { DeepSeekSettings.save(context, deepSeekKeyInput.trim()) }
                                        .onSuccess { hasDeepSeekKey = true; deepSeekKeyInput = ""; status = "DeepSeek 密钥已加密保存" }
                                        .onFailure { status = "密钥保存失败：${it.message}" }
                                }, enabled = deepSeekKeyInput.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                                    Text("加密保存 API Key")
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("允许云端分析", modifier = Modifier.weight(1f))
                                    Switch(checked = cloudEnabled, onCheckedChange = { enabled ->
                                        if (enabled && !hasDeepSeekKey) status = "请先保存 DeepSeek API Key"
                                        else {
                                            cloudEnabled = enabled
                                            context.livePrefs().edit()
                                                .putBoolean("deepseek_enabled", enabled).apply()
                                            status = if (enabled) "云端分析已开启，但仅在聊天输入框和键盘同时显示时调用" else "已关闭云端分析，恢复本机处理"
                                        }
                                    })
                                }
                                OutlinedButton(onClick = {
                                    context.livePrefs().edit()
                                        .putBoolean("deepseek_enabled", false)
                                        .putBoolean("compose_active", false).apply()
                                    DeepSeekSettings.clear(context)
                                    cloudEnabled = false; hasDeepSeekKey = false; deepSeekKeyInput = ""
                                    status = "已关闭云端分析并清除本机密钥"
                                }, modifier = Modifier.fillMaxWidth()) { Text("关闭云端并清除 API Key") }
                            }
                        }
                    }
                    "floating" -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("悬浮助手与权限", style = MaterialTheme.typography.titleLarge)
                                Text("无障碍读取在本机进行；它不会因为每两秒检查一次窗口就调用 DeepSeek。")
                                Button(onClick = {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }, modifier = Modifier.fillMaxWidth()) { Text("1. 开启 恋语军师 聊天文字读取") }
                                OutlinedButton(onClick = {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }, modifier = Modifier.fillMaxWidth()) { Text("2. 允许显示在其他应用上层") }
                                Button(onClick = {
                                    when {
                                        !modelReady -> status = "本机规则分析尚未就绪"
                                        !Settings.canDrawOverlays(context) -> status = "请先允许显示在其他应用上层"
                                        !isScreenReaderEnabled(context) -> {
                                            status = "请先启用 恋语军师 聊天文字读取"
                                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                        else -> {
                                            val overlayIntent = Intent(context, OverlayService::class.java)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(overlayIntent)
                                            else context.startService(overlayIntent)
                                            status = "半透明顶部悬浮面板已启动"
                                        }
                                    }
                                }, enabled = modelReady, modifier = Modifier.fillMaxWidth()) { Text("3. 启动悬浮面板") }
                                OutlinedButton(onClick = {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                        val speechIntent = Intent(context, LiveSpeechService::class.java)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(speechIntent)
                                        else context.startService(speechIntent)
                                        status = "实时语音识别已启动"
                                    } else microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }, modifier = Modifier.fillMaxWidth()) { Text("开启实时麦克风语音识别") }
                                OutlinedButton(onClick = {
                                    context.stopService(Intent(context, LiveSpeechService::class.java))
                                    status = "实时语音识别已停止"
                                }, modifier = Modifier.fillMaxWidth()) { Text("停止麦克风监听") }
                                OutlinedButton(onClick = { screenCaptureLauncher.launch(displayCaptureIntent()) },
                                    modifier = Modifier.fillMaxWidth()) { Text("授权整屏 OCR（可选，仅支持前台聊天）") }
                                OutlinedButton(onClick = {
                                    context.livePrefs().edit()
                                        .putBoolean("manual_screen_recognition", false)
                                        .putBoolean("ocr_reauthorization_needed", false)
                                        .putString("ocr_state", "你已手动关闭屏幕识别；无障碍识别独立运行").apply()
                                    context.stopService(Intent(context, ScreenOcrService::class.java))
                                    status = "屏幕 OCR 已停止"
                                }, modifier = Modifier.fillMaxWidth()) { Text("停止屏幕 OCR") }
                                OutlinedButton(onClick = {
                                    context.stopService(Intent(context, OverlayService::class.java)); status = "悬浮助手已停止"
                                }, modifier = Modifier.fillMaxWidth()) { Text("关闭悬浮面板") }
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("权限说明", style = MaterialTheme.typography.titleMedium)
                                Text("无障碍：读取聊天应用向 Android 开放的文字。")
                                Text("悬浮窗：右侧小云朵入口，点开展开，再手动开启聊天识别。")
                                Text("OCR：可选的屏幕识别；仅本地识别文字，不会单独触发云端分析。")
                            }
                        }
                    }
                    "status" -> {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("运行状态", style = MaterialTheme.typography.titleLarge)
                                    OutlinedButton(onClick = { refreshLocalData() }) { Text("刷新") }
                                }
                                Text("无障碍：$captureState")
                                Text("屏幕 OCR：$ocrState")
                                Text("实时语音：$speechState")
                                Text("悬浮窗：$overlayState")
                                Text("当前输入框：${if (context.livePrefs().getBoolean("compose_active", false)) "已聚焦且键盘显示" else "未打开，不会调用云端"}")
                                Text("最近分析：")
                                Text(analysis.ifBlank { "尚未收到分析结果。" })
                            }
                        }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("最近识别内容", style = MaterialTheme.typography.titleMedium)
                                Text(screenText.ifBlank { "尚未识别到文字。" })
                                Text("最近 OCR：$ocrText", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = {
                                    context.livePrefs().edit().clear().apply()
                                    analysis = ""; screenText = ""; ocrText = ""
                                }) { Text("清除本机屏幕内容") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}


@Composable
private fun RelationshipProfileCard() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(RelationshipProfile.load(context)) }
    var contactInput by remember { mutableStateOf(profile.contactName) }
    var savedNames by remember { mutableStateOf(RelationshipProfile.savedContacts(context)) }
    var message by remember { mutableStateOf("资料仅保存在本机") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("我的人设资料卡", style = MaterialTheme.typography.titleLarge)
            Text("人设会影响分析语气、回复风格和关系建议。")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("真诚自然", "幽默风趣", "成熟稳重", "温柔体贴", "自信直接").forEach { preset ->
                    OutlinedButton(onClick = {
                        val style = when (preset) {
                            "幽默风趣" -> "轻松幽默、善于接梗，但不过度油腻"
                            "成熟稳重" -> "表达清晰、稳重克制、有担当"
                            "温柔体贴" -> "温和耐心、善于倾听、关注感受"
                            "自信直接" -> "坦率自信、简洁明确、尊重边界"
                            else -> "真诚、自然、有分寸"
                        }
                        profile = profile.copy(personaName = preset, personaStyle = style)
                    }) { Text(preset) }
                }
            }
            OutlinedTextField(profile.personaName, { profile = profile.copy(personaName = it) }, label = { Text("人设名称") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(profile.personaStyle, { profile = profile.copy(personaStyle = it) }, label = { Text("表达风格 / 说话习惯") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(profile.personaGoal, { profile = profile.copy(personaGoal = it) }, label = { Text("沟通目标") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(profile.personaNotes, { profile = profile.copy(personaNotes = it) }, label = { Text("我的兴趣、职业、擅长话题等") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(profile.boundaries, { profile = profile.copy(boundaries = it) }, label = { Text("我的边界与原则") }, modifier = Modifier.fillMaxWidth())
            Text("对方关系资料卡", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(contactInput, { contactInput = it }, label = { Text("联系人名称 / 昵称") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                profile = RelationshipProfile.switchContact(context, profile, contactInput.trim())
                contactInput = profile.contactName
                savedNames = RelationshipProfile.savedContacts(context)
                message = "已切换或新建独立联系人档案"
            }, enabled = contactInput.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("保存当前资料并切换 / 新建联系人") }
            savedNames.forEach { name ->
                OutlinedButton(onClick = {
                    profile = RelationshipProfile.switchContact(context, profile, name)
                    contactInput = name
                    message = "已载入联系人：" + name
                }, modifier = Modifier.fillMaxWidth()) { Text("载入：" + name) }
            }
            OutlinedTextField(profile.relationType, { profile = profile.copy(relationType = it) }, label = { Text("关系类型（朋友、暧昧、伴侣、同事等）") }, modifier = Modifier.fillMaxWidth())
            val roadmap = RelationshipRoadmap.step(RelationshipRoadmap.phase(profile.relationStage))
            Text("关系阶段（本人确认）：" + roadmap.label, style = MaterialTheme.typography.titleMedium)
            Text("只有双方真实回应才能进入下一阶段；不会用消息数量或分数推断对方的感情。")
            RelationshipRoadmap.labels.chunked(3).forEach { stages ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    stages.forEach { stage ->
                        androidx.compose.material3.FilterChip(selected = roadmap.label == stage,
                            onClick = { profile = profile.copy(relationStage = stage) },
                            label = { Text(stage) })
                    }
                }
            }
            Text("这阶段的目标：${roadmap.goal}")
            roadmap.discuss.forEach { task -> Text("· $task") }
            Text("表达参考（不是必须照念）：${roadmap.sample}")
            Text("进入下一阶段的依据：${roadmap.advanceWhen}")
            RelationshipTreePanel(contact = profile.contactName, confirmedStage = profile.relationStage)
            OutlinedTextField(profile.contactNotes, { profile = profile.copy(contactNotes = it) }, label = { Text("对方资料与互动记录（尽量记录事实和时间）") }, modifier = Modifier.fillMaxWidth())
            Text("亲近度主观参考：" + profile.warmthScore + "/100")
            Slider(value = profile.warmthScore.toFloat(), onValueChange = { profile = profile.copy(warmthScore = it.toInt()) }, valueRange = 0f..100f)
            Text("这是你手动设定的参考值，不是系统测得的好感概率。系统会结合对话证据给出趋势提示。")
            Button(onClick = {
                RelationshipProfile.save(context, profile)
                savedNames = RelationshipProfile.savedContacts(context)
                message = "人设与联系人资料已保存在本机"
            }, modifier = Modifier.fillMaxWidth()) { Text("保存人设与关系资料卡") }
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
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


@Composable
private fun KnowledgeLibraryCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("把你认可的情感导师文章、聊天案例总结或视频字幕放在这里。保存后只在本机检索，不会自动上传。") }
    var items by remember { mutableStateOf(KnowledgeLibrary.items(context)) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("军师学习资料库", style = MaterialTheme.typography.titleLarge)
            Text("这是你放置外部学习资料的位置：可以粘贴文章/课程笔记/视频字幕，也可以导入可直接读取的网页文字。资料经你主动保存后，才会进入本机模型的分析上下文。")
            OutlinedTextField(
                value = title, onValueChange = { title = it },
                label = { Text("资料标题 / 策略主题") }, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = notes, onValueChange = { notes = it },
                label = { Text("粘贴学习内容、案例或视频字幕") },
                minLines = 5, modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                runCatching { KnowledgeLibrary.addText(context, title, notes) }
                    .onSuccess { count ->
                        items = KnowledgeLibrary.items(context)
                        title = ""; notes = ""
                        status = "已保存到本机知识库，共 $count 条资料。"
                    }.onFailure { status = "保存失败：${it.message}" }
            }, enabled = notes.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("保存文字资料到本机知识库")
            }
            OutlinedTextField(
                value = url, onValueChange = { url = it },
                label = { Text("网页 / 文章链接（http 或 https）") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    val target = url.trim()
                    scope.launch {
                        status = "正在读取网页文字……"
                        runCatching { KnowledgeLibrary.importWebPage(context, target) }
                            .onSuccess {
                                status = it
                                items = KnowledgeLibrary.items(context)
                                url = ""
                            }.onFailure { error ->
                                status = "网页导入失败：${error.message ?: "无法读取"}。可改为粘贴正文或字幕。"
                            }
                    }
                },
                enabled = url.startsWith("https://") || url.startsWith("http://"),
                modifier = Modifier.fillMaxWidth()
            ) { Text("读取网页文字并加入知识库") }
            Text("视频平台链接通常无法直接读取视频本身。请把字幕/文字稿粘贴到上方；后续再接入专门的视频字幕与关键帧解析。")
            Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("已保存资料（${items.size}/40）", style = MaterialTheme.typography.titleMedium)
            items.takeLast(8).reversed().forEach { item ->
                Text("• ${item.title}", style = MaterialTheme.typography.bodyMedium)
                Text(item.source, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = {
                KnowledgeLibrary.removeAll(context)
                items = emptyList()
                status = "本机学习资料已清空。"
            }, enabled = items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("清空本机学习资料")
            }
        }
    }
}
