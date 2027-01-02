package com.suncli.groksocial.capture
import com.suncli.groksocial.v2.*

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.suncli.groksocial.accessibility.ChatBubbleClassifier
import com.suncli.groksocial.accessibility.MessageAttribution
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.accessibility.ScreenCaptureGate
import com.suncli.groksocial.accessibility.CaptureScope
import com.suncli.groksocial.ai.ChatHistoryStore
import com.suncli.groksocial.ai.ChatHistoryCore
import com.suncli.groksocial.ai.HistoryMessage
import com.suncli.groksocial.ai.LocalVisualInsight
import com.suncli.groksocial.ai.LocalVoiceTranscriber
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/** User-consented screen OCR. Android displays its own screen-capture indicator. */
class ScreenOcrService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val processing = AtomicBoolean(false)
    private var lastOcrAt = 0L
    private val visualJobs = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val visualBusy = AtomicBoolean(false)
    private var lastVisualTime=0L
    private var lastVisualScope: CaptureScope? = null
    @Volatile private var playbackRequested = false
    @Volatile private var playbackRecorder: AudioRecord? = null
    private var playbackJob: Job? = null
    @Volatile private var destroying = false
    @Volatile private var stoppedBySystem = false
    private var startupFailed = false
    @Volatile private var captureGeometryMatches = true
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        if (intent.action == ACTION_PLAYBACK_START) { if (projection == null) stopSelf() else startPlayback(); return START_NOT_STICKY }
        if (intent.action == ACTION_PLAYBACK_STOP) { if (projection == null) stopSelf() else stopPlayback(); return START_NOT_STICKY }
        startForegroundCompat()
        val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_RESULT_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(code, data)
            startCapture()
            livePrefs().edit()
                .putBoolean("manual_screen_recognition", true)
                .putBoolean("ocr_reauthorization_needed", false)
                .putString("ocr_state", "屏幕 OCR 运行中（系统录屏指示可见）").apply()
        } catch (e: Exception) {
            startupFailed = true
            livePrefs().edit()
                .putBoolean("manual_screen_recognition", false)
                .putBoolean("ocr_reauthorization_needed", true)
                .putString("ocr_state", "OCR 启动失败，请重新授权：${e.message}").apply()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun stopPlayback() {
        playbackRequested = false
        runCatching { playbackRecorder?.stop() }
    }

    /** Only explicitly requested, UID-scoped, Android-permitted playback; never records the mic. */
    private fun startPlayback() {
        val prefs = livePrefs()
        if (playbackJob?.isActive == true) return
        val activeProjection = projection
        val recordingEpoch=Cards.epoch
        val scope = ScreenReaderService.currentOcrScope()
        if (Build.VERSION.SDK_INT < 29 || activeProjection == null || scope == null ||
            !ScreenCaptureGate.allowsAnalysis() ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putString("playback_state","请开启聊天与截图识别、授予录音权限并进入目标会话；此设备需Android 10以上。").apply()
            return
        }
        val uid = runCatching { packageManager.getApplicationInfo(scope.sourcePackage,0).uid }.getOrNull()
        if (uid == null) {
            prefs.edit().putString("playback_state","无法确认目标应用，未录制任何音频。").apply()
            return
        }
        playbackRequested = true
        prefs.edit().putString("latest_playback_text","").putString("playback_state","正在准备离线中文语音模型，请等提示再播放语音。").apply()
        playbackJob = visualJobs.launch {
            var recorder: AudioRecord? = null
            var result = ""
            var lostScope = false
            try {
                LocalVoiceTranscriber.Session(this@ScreenOcrService).use { session ->
                    if (!playbackRequested || destroying || !ScreenCaptureGate.allowsAnalysis()) return@launch
                    val current = ScreenReaderService.currentOcrScope()
                    if (recordingEpoch!=Cards.epoch || current?.sourcePackage != scope.sourcePackage || current?.contact != scope.contact) { lostScope = true; return@launch }
                    val config = AudioPlaybackCaptureConfiguration.Builder(activeProjection)
                        .addMatchingUid(uid)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .build()
                    val audioFormat = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
                    val min = AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                    require(min > 0) { "设备不支持16kHz播放音频读取。" }
                    val read = AudioRecord.Builder().setAudioFormat(audioFormat).setBufferSizeInBytes(maxOf(min,6400))
                        .setAudioPlaybackCaptureConfig(config).build()
                    recorder = read; playbackRecorder = read
                    require(read.state==AudioRecord.STATE_INITIALIZED) { "系统未开放播放音频捕获。" }
                    if (!playbackRequested || !ScreenCaptureGate.allowsAnalysis()) return@launch
                    read.startRecording()
                    prefs.edit().putString("playback_state","仅当前应用允许捕获的播放语音，最长20秒；请播放语音，或点停止。").apply()
                    val buffer=ShortArray(3200)
                    val deadline=SystemClock.elapsedRealtime()+20_000L
                    var audiblyNonzero=false
                    while(playbackRequested && !destroying && ScreenCaptureGate.allowsAnalysis() && SystemClock.elapsedRealtime()<deadline) {
                        val nowScope=ScreenReaderService.currentOcrScope()
                        if(recordingEpoch!=Cards.epoch || nowScope?.sourcePackage!=scope.sourcePackage || nowScope?.contact!=scope.contact){lostScope=true;break}
                        val n=read.read(buffer,0,buffer.size,AudioRecord.READ_NON_BLOCKING)
                        if(n<0)break
                        if(n>0){
                            val data=if(n==buffer.size) buffer else buffer.copyOf(n)
                            if(data.any{ kotlin.math.abs(it.toInt())>80 }) audiblyNonzero=true
                            result=session.accept(data)
                        }else kotlinx.coroutines.delay(30L)
                    }
                    if (!lostScope && ScreenCaptureGate.allowsAnalysis()) {
                        result=session.finish()
                        if(recordingEpoch!=Cards.epoch || !ScreenCaptureGate.allowsAnalysis()){lostScope=true;return@launch}
                        val message = if(result.isNotBlank()) "离线转写完成，请核对并确认发送者。" else if(!audiblyNonzero) "没有读到目标应用允许捕获的音频；该语音可能受系统或应用限制。可主动选择音频文件转写。" else "已读取允许的播放音频，但没有识别到清晰话语。"
                        prefs.edit().putString("latest_playback_text",result.take(3000)).putString("playback_state",message).apply()
                    }
                }
            } catch(cancelled:CancellationException){throw cancelled}
            catch(error:Throwable){prefs.edit().putString("playback_state","播放语音转写暂不可用：${error.message ?: "设备/应用未开放"}").apply()}
            finally{
                runCatching{recorder?.stop()}; runCatching{recorder?.release()}
                playbackRecorder=null;playbackRequested=false
                if(lostScope || !ScreenCaptureGate.allowsAnalysis()) prefs.edit().putString("latest_playback_text","").putString("playback_state","会话切换或识别已暂停，停止播放转写。").apply()
            }
        }
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi
        worker = HandlerThread("grok-screen-ocr").also { it.start() }
        handler = Handler(worker!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader!!.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            if (!captureGeometryMatches) { image.close(); return@setOnImageAvailableListener }
            val scanning = ScreenCaptureGate.historyPaused && ChatHistoryStore.active() != null
            if (!ScreenCaptureGate.canRead() || (ScreenCaptureGate.historyPaused && !scanning)) { image.close(); return@setOnImageAvailableListener }
            if (processing.get()) { image.close(); return@setOnImageAvailableListener }
            val ticket=if(!scanning && getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==false) OneShot.claim() else null
            if ((ticket==null && System.currentTimeMillis() - lastOcrAt < 900L) || !processing.compareAndSet(false, true)) { image.close(); return@setOnImageAvailableListener }
            lastOcrAt = System.currentTimeMillis()
            val scope = if(ticket!=null) CaptureScope("",-1,"","",ticket.target.bottom) else ScreenReaderService.currentOcrScope()
            if (scope == null) {
                livePrefs().edit()
                    .putString("ocr_state", "截图已授权，自动范围未确认。请在聊天页点「确认聊天区」").apply()
                image.close(); processing.set(false); return@setOnImageAvailableListener
            }

            val frameAt = SystemClock.elapsedRealtime()
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedWidth = rowStride / pixelStride
                val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                plane.buffer.rewind()
                padded.copyPixelsFromBuffer(plane.buffer)
                val bitmap = Bitmap.createBitmap(padded, 0, 0, width, height)
                if (bitmap !== padded) padded.recycle()
                image.close()
                if(ticket!=null){
                    Handler(android.os.Looper.getMainLooper()).post {
                        if(destroying || stoppedBySystem || !captureGeometryMatches){
                            bitmap.recycle();processing.set(false)
                        } else ScopedRead.process(ticket,bitmap,recognizer){processing.set(false)}
                    }
                    return@setOnImageAvailableListener
                }
                if (!scanning && (scope !== lastVisualScope || frameAt-lastVisualTime>=6000L) && !visualBusy.get()) {
                    val region = ScreenReaderService.currentImageRegion(scope)
                    if (region != null && region.left >= 0 && region.top >= 0 && region.right <= width && region.bottom <= height && region.width() >= 32 && region.height() >= 32 &&
                        visualBusy.compareAndSet(false,true)) {
                        lastVisualScope = scope
                        lastVisualTime=frameAt
                        try {
                            val crop = Bitmap.createBitmap(bitmap,region.left,region.top,region.width(),region.height())
                            val copy = if (crop === bitmap) crop.copy(Bitmap.Config.ARGB_8888,false) else crop
                            visualJobs.launch {
                                try {
                                    val evidence = LocalVisualInsight.inspectBitmap(copy)
                                    val brief = (evidence.visibleText.take(200) + if (evidence.labels.isNotEmpty()) "\n候选类别：" + evidence.labels.take(4).joinToString("、") else "").trim()
                                    ScreenReaderService.acceptVisualEvidence(scope,if(brief.isBlank()) "" else "可见图片区域候选（未确认发送者或表情含义）：" + brief,frameAt)
                                } catch (_: Throwable) { if (!copy.isRecycled) copy.recycle() }
                                finally { visualBusy.set(false) }
                            }
                        } catch (_: Throwable) { visualBusy.set(false) }
                    }
                }
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { result ->
                        if (destroying || stoppedBySystem || !captureGeometryMatches) return@addOnSuccessListener
                        val screenWidth = width
                        val screenHeight = height
                        val blocks = result.textBlocks
                        val sourceBlocks = blocks.flatMap { block->block.lines.map { it to block } }.toMap()
                        val allLines = blocks.flatMap { it.lines }
                            .sortedWith(compareBy({ it.boundingBox?.top ?: Int.MAX_VALUE }, { it.boundingBox?.left ?: Int.MAX_VALUE }))
                        val historyLabels = allLines.mapNotNull { line ->
                            val b = line.boundingBox ?: return@mapNotNull null
                            val text = line.text.trim()
                            if (ChatHistoryCore.isVisibleTimeLabel(text) && kotlin.math.abs((b.left+b.right)/2-screenWidth/2) <= screenWidth*0.15f && b.top >= screenHeight*0.14f && b.bottom <= scope.composerTop) b.top to text else null
                        }
                        val observed = System.currentTimeMillis()
                        val acceptedTops = mutableListOf<Int>()
                        val bubbles = mutableListOf<HistoryMessage>()
                        var previousLine:com.google.mlkit.vision.text.Text.Line?=null
                        for(line in allLines) {
                                val value = line.text.trim()
                                val bounds = line.boundingBox
                                if (bounds == null || isCoachOverlayText(value) ||
                                    value.contains("验证码") || value.contains("支付密码") || value == "复制" || value == "填入" || historyLabels.any { it.first == bounds.top && it.second == value } ||
                                    !ChatBubbleClassifier.ocrLineAllowed(
                                        value, bounds.left, bounds.top, bounds.right, bounds.bottom,
                                        screenWidth, screenHeight, scope.composerTop
                                    )) {
                                    previousLine=null
                                    continue
                                } else {
                                    val attribution = MessageAttribution.classify(
                                        bounds.left, bounds.right, screenWidth
                                    )
                                    val prev=previousLine
                                    val b=prev?.boundingBox
                                    val previous=bubbles.lastOrNull()
                                    val same=prev!=null && b!=null && previous!=null && sourceBlocks[line]===sourceBlocks[prev] &&
                                        bounds.top-b.bottom in 0..(b.height()*0.48f).toInt() &&
                                        kotlin.math.abs(bounds.left-b.left)<screenWidth*0.025f &&
                                        (previous.sender==attribution.sender.label || attribution.sender==MessageAttribution.Sender.UNKNOWN)
                                    if(same && previous!=null) {
                                        bubbles[bubbles.lastIndex]=previous.copy(text=previous.text+" "+value)
                                    } else {
                                        acceptedTops.add(bounds.top)
                                        bubbles.add(HistoryMessage(attribution.sender.label, value, historyLabels.filter { it.first < bounds.top }.maxByOrNull { it.first }?.second.orEmpty(), observed))
                                    }
                                    previousLine=line
                                }
                            }
                        val rows=bubbles.toList()
                        if (scanning) ScreenReaderService.acceptHistoryOcr(scope, rows.takeLast(60), frameAt)
                        else {
                            val text = rows.takeLast(60).joinToString("\n") { "${it.sender}：${it.text}" }
                            ScreenReaderService.acceptOcr(scope, text, rows.size, frameAt, acceptedTops.takeLast(60))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (!destroying && !stoppedBySystem && ScreenCaptureGate.canRead())
                            livePrefs().edit()
                                .putString("ocr_state", "文字识别失败：${error.javaClass.simpleName}，正在重试").apply()
                    }
                    .addOnCompleteListener {
                        bitmap.recycle()
                        processing.set(false)
                    }
            } catch (error: Exception) {
                Log.e("GrokSocial", "Screen OCR frame processing failed", error)
                runCatching { image.close() }
                processing.set(false)
            }
        }, handler)
        projection?.registerCallback(object : MediaProjection.Callback() {
            // OEMs may still return a single-app projection or a resized surface.
            // Never attribute its pixels to a different active chat or use stale geometry.
            override fun onCapturedContentResize(contentWidth: Int, contentHeight: Int) {
                captureGeometryMatches = contentWidth == width && contentHeight == height
                if (!captureGeometryMatches) {
                    livePrefs().edit()
                        .putString("ocr_state", "截图范围与整屏尺寸不一致；请停止截图并重新授权整屏").apply()
                    ScreenReaderService.invalidateOcr()
                }
            }
            override fun onStop() {
                if (destroying) return
                stoppedBySystem = true
                val prefs = livePrefs()
                // System lock or revocation ends the MediaProjection session.
                // Never reuse a revoked consent token or restart it silently.
                if (prefs.getBoolean("manual_screen_recognition", false)) {
                    prefs.edit().putBoolean("manual_screen_recognition", false)
                        .putBoolean("ocr_reauthorization_needed", true)
                        .putString("ocr_state", "系统已结束截图授权（锁屏或撤销）；解锁后请点重新授权截图，无障碍识别独立运行").apply()
                    ScreenReaderService.invalidateOcr()
                }
                stopSelf()
            }
        }, handler)
        virtualDisplay = projection?.createVirtualDisplay(
            "GrokSocialScreenOCR", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface, null, handler
        ) ?: error("未能创建已授权的截图采集会话")
    }

    private fun isCoachOverlayText(value: String): Boolean {
        val normalized = value.replace(Regex("[\\r\\n\\t ·•:：]+"), "").lowercase()
        val markers = listOf(
            "军师", "实时建议", "纠正归属", "开启截图识别", "关闭截图识别",
            "复制后粘贴", "调整大小", "收起", "展开", "首选回复",
            "轻松备选", "直接备选", "回复建议", "局势判断", "节奏建议",
            "一句话拆解", "情绪价值", "人设一致性", "互动投入", "关系阶段",
            "识别统计", "候选消息", "识别状态", "截图状态", "重新授权截图", "本地军师", "分析模式", "归属原则", "本地能力"
        )
        return markers.any { normalized.contains(it.lowercase()) }
    }

    private fun startForegroundCompat() {
        val channel = "grok_screen_ocr"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "屏幕文字识别", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Grok Social 正在识别屏幕文字")
            .setContentText("屏幕捕获由你授权，可随时停止")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1109, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(1109, notification)
    }

    override fun onDestroy() {
        stopPlayback()
        visualJobs.cancel()
        destroying = true
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        worker?.quitSafely()
        runCatching { recognizer.close() }
        val prefs = livePrefs()
        if (!stoppedBySystem && !startupFailed && prefs.getBoolean("manual_screen_recognition", false)) {
            prefs.edit().putBoolean("manual_screen_recognition", false)
                .putBoolean("ocr_reauthorization_needed", true)
                .putString("ocr_state", "截图服务已结束；请重新授权截图，无障碍识别独立运行").apply()
        } else {
            prefs.edit().putBoolean("manual_screen_recognition", false).apply()
        }
        ScreenReaderService.invalidateOcr()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAYBACK_START = "com.suncli.groksocial.PLAYBACK_START"
        const val ACTION_PLAYBACK_STOP = "com.suncli.groksocial.PLAYBACK_STOP"
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
    }
}
