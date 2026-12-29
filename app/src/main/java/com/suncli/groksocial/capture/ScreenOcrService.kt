package com.suncli.groksocial.capture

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
    @Volatile private var destroying = false
    @Volatile private var stoppedBySystem = false
    private var startupFailed = false
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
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
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
                .putBoolean("manual_screen_recognition", true)
                .putBoolean("ocr_reauthorization_needed", false)
                .putString("ocr_state", "屏幕 OCR 运行中（系统录屏指示可见）").apply()
        } catch (e: Exception) {
            startupFailed = true
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
                .putBoolean("manual_screen_recognition", false)
                .putBoolean("ocr_reauthorization_needed", true)
                .putString("ocr_state", "OCR 启动失败，请重新授权：${e.message}").apply()
            stopSelf()
        }
        return START_NOT_STICKY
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
            if (!ScreenCaptureGate.allowsAnalysis()) { image.close(); return@setOnImageAvailableListener }
            if (System.currentTimeMillis() - lastOcrAt < 900L || !processing.compareAndSet(false, true)) { image.close(); return@setOnImageAvailableListener }
            lastOcrAt = System.currentTimeMillis()
            val scope = ScreenReaderService.currentOcrScope()
            if (scope == null) { image.close(); processing.set(false); return@setOnImageAvailableListener }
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
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { result ->
                        if (destroying || stoppedBySystem) return@addOnSuccessListener
                        val screenWidth = width
                        val screenHeight = height
                        val allLines = result.textBlocks.flatMap { it.lines }
                            .sortedWith(compareBy({ it.boundingBox?.top ?: Int.MAX_VALUE }, { it.boundingBox?.left ?: Int.MAX_VALUE }))
                        val directionalLines = allLines.mapNotNull { line ->
                                val value = line.text.trim()
                                val bounds = line.boundingBox
                                if (bounds == null || isCoachOverlayText(value) ||
                                    value == "复制" || value == "填入" ||
                                    !ChatBubbleClassifier.ocrLineAllowed(
                                        value, bounds.left, bounds.top, bounds.right, bounds.bottom,
                                        screenWidth, screenHeight, scope.composerTop
                                    )) {
                                    null
                                } else {
                                    val attribution = MessageAttribution.classify(
                                        bounds.left, bounds.right, screenWidth
                                    )
                                    "${attribution.sender.label}：$value"
                                }
                            }
                        val text = directionalLines.takeLast(60).joinToString("\n")
                        ScreenReaderService.acceptOcr(scope, text, directionalLines.size, frameAt)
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
            override fun onStop() {
                if (destroying) return
                stoppedBySystem = true
                val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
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
        destroying = true
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        worker?.quitSafely()
        runCatching { recognizer.close() }
        val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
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
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
    }
}
