package com.suncli.groksocial

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.media.projection.MediaProjectionManager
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
import com.suncli.groksocial.capture.ScreenOcrService
import com.suncli.groksocial.capture.LiveSpeechService
import com.suncli.groksocial.ai.LocalAiEngine
import com.suncli.groksocial.ai.DeepSeekSettings
import com.suncli.groksocial.ai.RelationshipProfile
import com.suncli.groksocial.overlay.OverlayService
import kotlinx.coroutines.launch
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
    var modelReady by remember { mutableStateOf(LocalAiEngine.isModelReady(context)) }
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
    var cloudEnabled by remember { mutableStateOf(context.getSharedPreferences("local_screen_context", 0).getBoolean("deepseek_enabled", false)) }
    var selectedSection by remember { mutableStateOf("home") }

    val projectionManager = remember {
        context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }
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
            val captureIntent = Intent(context, ScreenOcrService::class.java).apply {
                putExtra(ScreenOcrService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenOcrService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(captureIntent)
            else context.startService(captureIntent)
            context.getSharedPreferences("local_screen_context", 0).edit()
                .putBoolean("manual_screen_recognition", true).apply()
            status = "屏幕 OCR 已获系统授权，正在持续识别；悬浮窗保持运行"
        } else {
            context.getSharedPreferences("local_screen_context", 0).edit()
                .putBoolean("manual_screen_recognition", false).apply()
            status = "你取消了屏幕捕获授权，OCR 未启动"
        }
        (context as? MainActivity)?.clearCaptureRequest()
        if (launchedFromOverlay) (context as? MainActivity)?.finish()
    }

    LaunchedEffect(requestScreenCapture) {
        if (requestScreenCapture) screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    fun refreshLocalData() {
        val prefs = context.getSharedPreferences("local_screen_context", 0)
        analysis = prefs.getString("latest_analysis", "").orEmpty()
        screenText = prefs.getString("latest_text", "").orEmpty()
        ocrText = prefs.getString("latest_ocr_text", "").orEmpty()
        captureState = prefs.getString("capture_state", "无障碍服务尚未报告状态").orEmpty()
        ocrState = prefs.getString("ocr_state", "屏幕 OCR 尚未启动").orEmpty()
        speechState = prefs.getString("speech_state", "实时语音识别尚未启动").orEmpty()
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
                Text("选择功能模块，进入后再查看详细设置", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("home" to "首页", "floating" to "悬浮助手", "cloud" to "DeepSeek").forEach { item ->
                            OutlinedButton(onClick = { selectedSection = item.first }, modifier = Modifier.weight(1f)) { Text(item.second) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("profile" to "人设档案", "status" to "识别状态").forEach { item ->
                            OutlinedButton(onClick = { selectedSection = item.first }, modifier = Modifier.weight(1f)) { Text(item.second) }
                        }
                    }
                }
                if (selectedSection == "home") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedSection == "home") {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("功能入口", style = MaterialTheme.typography.titleLarge)
                            Text("聊天分析只会在你打开聊天输入框、光标聚焦且键盘显示时触发。浏览屏幕时只在本机读取，不调用 DeepSeek。")
                            Button(onClick = { selectedSection = "floating" }, modifier = Modifier.fillMaxWidth()) { Text("设置悬浮助手与权限") }
                            Button(onClick = { selectedSection = "cloud" }, modifier = Modifier.fillMaxWidth()) { Text("DeepSeek 云端模型设置") }
                            Button(onClick = { selectedSection = "profile" }, modifier = Modifier.fillMaxWidth()) { Text("人设与联系人关系档案") }
                            Button(onClick = { selectedSection = "status" }, modifier = Modifier.fillMaxWidth()) { Text("查看识别状态与最近内容") }
                        }
                    }
                }
                Text("本机离线军师", style = MaterialTheme.typography.titleLarge)
                        Text("默认使用本机规则分析，不上传聊天内容；可提供多种回复风格。它不是大语言模型。")
                        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                }

                if (selectedSection == "profile") {
                RelationshipProfileCard()

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("主动和军师对话", style = MaterialTheme.typography.titleLarge)
                        Text("你可以主动汇报关系进度，军师会逐项追问对方资料、互动经历和你的目标，并按联系人长期保存在本机。")
                        Button(onClick = {
                            context.startActivity(Intent(context, RelationshipCoachActivity::class.java))
                        }, modifier = Modifier.fillMaxWidth()) { Text("进入军师对话 · 建立关系档案") }
                    }
                }

                }

                if (selectedSection == "cloud") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("可选云端大模型 · DeepSeek", style = MaterialTheme.typography.titleLarge)
                        Text("默认关闭。只有你保存 API Key 并主动开启后，识别到的聊天文字才会发送到 DeepSeek；可能产生 API 费用。密钥使用 Android Keystore 加密保存在本机。")
                        OutlinedTextField(
                            value = deepSeekKeyInput,
                            onValueChange = { deepSeekKeyInput = it },
                            label = { Text("DeepSeek API Key") },
                            placeholder = { Text(if (hasDeepSeekKey) "已保存密钥；输入新密钥可替换" else "粘贴你自己的 API Key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                runCatching { DeepSeekSettings.save(context, deepSeekKeyInput.trim()) }
                                    .onSuccess {
                                        hasDeepSeekKey = true
                                        deepSeekKeyInput = ""
                                        status = "DeepSeek 密钥已加密保存"
                                    }
                                    .onFailure { status = "密钥保存失败：${it.message}" }
                            },
                            enabled = deepSeekKeyInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("加密保存 API Key") }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("允许云端分析", modifier = Modifier.weight(1f))
                            Switch(
                                checked = cloudEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && !hasDeepSeekKey) {
                                        status = "请先保存 DeepSeek API Key"
                                    } else {
                                        cloudEnabled = enabled
                                        context.getSharedPreferences("local_screen_context", 0).edit()
                                            .putBoolean("deepseek_enabled", enabled).apply()
                                        status = if (enabled) "云端分析已开启：聊天文字会发送给 DeepSeek" else "已关闭云端分析，恢复本机处理"
                                    }
                                }
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                context.getSharedPreferences("local_screen_context", 0).edit().putBoolean("deepseek_enabled", false).apply()
                                DeepSeekSettings.clear(context)
                                cloudEnabled = false
                                hasDeepSeekKey = false
                                deepSeekKeyInput = ""
                                status = "已关闭云端分析并清除本机密钥"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("关闭云端并清除 API Key") }
                    }
                }

                }

                if (selectedSection == "floating") {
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
                            onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                    val speechIntent = Intent(context, LiveSpeechService::class.java)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(speechIntent)
                                    else context.startService(speechIntent)
                                    status = "实时语音识别已启动"
                                } else microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("5. 开启实时麦克风语音识别") }
                        OutlinedButton(
                            onClick = {
                                context.stopService(Intent(context, LiveSpeechService::class.java))
                                status = "实时语音识别已停止"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("停止麦克风监听") }
                        OutlinedButton(
                            onClick = { screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent()) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("4. 授权当前屏幕 OCR（Android 系统会提示录屏）") }
                        OutlinedButton(
                            onClick = {
                                context.stopService(Intent(context, ScreenOcrService::class.java))
                                status = "屏幕 OCR 已停止"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("停止屏幕 OCR") }
                        OutlinedButton(
                            onClick = { context.stopService(Intent(context, OverlayService::class.java)); status = "悬浮助手已停止" },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("关闭悬浮面板") }
                    }
                }

                }

                if (selectedSection == "floating") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("使用手册 · 必须开启的权限", style = MaterialTheme.typography.titleLarge)
                        Text("① 无障碍服务：进入系统设置 → 无障碍 → Grok Social → 开启，用于读取聊天应用开放的文字。")
                        Text("② 显示在其他应用上层：在系统弹窗中允许，用于把半透明分析面板显示在聊天界面上方。")
                        Text("③ 后台运行：若手机自动关闭悬浮窗，请在电池/后台管理中允许 Grok Social 后台运行。")
                        Text("屏幕 OCR：点上方授权按钮后，Android 会显示系统录屏授权提示和捕获指示；可随时停止。麦克风语音识别需主动授权并开启；内部播放音频直采尚未接入。")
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
                        Text("实时语音：$speechState", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("悬浮窗：$overlayState", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(analysis.ifBlank { "尚未收到分析结果。打开聊天界面并确保无障碍服务已启用。" })
                    }
                }

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("最近 OCR 识别内容", style = MaterialTheme.typography.titleMedium)
                        Text(ocrText.ifBlank { "尚未获得屏幕 OCR 结果。" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                }

                if (selectedSection == "status") {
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
            Text("关系阶段：" + profile.relationStage)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("初识", "熟悉中", "稳定互动", "暧昧观察", "亲密关系", "需要冷静").forEach { stage ->
                    OutlinedButton(onClick = { profile = profile.copy(relationStage = stage) }) { Text(stage) }
                }
            }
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
