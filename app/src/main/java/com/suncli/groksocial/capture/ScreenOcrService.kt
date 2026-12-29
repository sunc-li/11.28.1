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
import com.suncli.groksocial.ai.DeepSeekClient
import com.suncli.groksocial.accessibility.MessageAttribution
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** User-consented screen OCR. Android displays its own screen-capture indicator. */
class ScreenOcrService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private val processing = AtomicBoolean(false)
    private var lastOcrAt = 0L
    private var lastOcrSnapshot = ""
    private var lastOcrAnalysisAt = 0L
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
                .putString("ocr_state", "屏幕 OCR 运行中（系统录屏指示可见）").apply()
        } catch (e: Exception) {
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
                .putString("ocr_state", "OCR 启动失败：${e.message}").apply()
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
            if (System.currentTimeMillis() - lastOcrAt < 900L || !processing.compareAndSet(false, true)) { image.close(); return@setOnImageAvailableListener }
            lastOcrAt = System.currentTimeMillis()
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedWidth = rowStride / pixelStride
                val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                plane.buffer.rewind()
                padded.copyPixelsFromBuffer(plane.buffer)
                val bitmap = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                image.close()
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { result ->
                        val screenWidth = resources.displayMetrics.widthPixels
                        val screenHeight = resources.displayMetrics.heightPixels
                        val allLines = result.textBlocks.flatMap { it.lines }
                        val contactCandidate = allLines
                            .filter { line ->
                                val box = line.boundingBox
                                val value = line.text.trim()
                                box != null && box.top < screenHeight * 0.17f &&
                                    value.length in 2..24 && value !in setOf("微信", "消息", "返回", "聊天", "通讯录", "发现", "设置")
                            }
                            .sortedBy { it.boundingBox?.top ?: Int.MAX_VALUE }
                            .firstOrNull()?.text?.trim().orEmpty()
                        val directionalLines = allLines.mapNotNull { line ->
                                val value = line.text.trim()
                                val bounds = line.boundingBox
                                if (value.length < 2 || bounds == null ||
                                    value.contains("军师") || value == "复制" || value == "填入" ||
                                    value.contains("开启截图识别") || value.contains("关闭截图识别")) {
                                    null
                                } else {
                                    val attribution = MessageAttribution.classify(
                                        bounds.left, bounds.right, screenWidth
                                    )
                                    "${attribution.sender.label}：$value"
                                }
                            }
                        val text = directionalLines.distinct().joinToString("\n")
                        if (text.isNotBlank() && text != lastOcrSnapshot) {
                            lastOcrSnapshot = text
                            val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
                            val edit = prefs.edit().putString("latest_ocr_text", text)
                                .putLong("ocr_at", System.currentTimeMillis())
                                .putString("suggestion_mode", "reply")
                            if (contactCandidate.isNotBlank()) edit.putString("contact_display_name", contactCandidate)
                            edit.apply()
                            // OCR supplements accessibility text; only changed OCR snapshots trigger analysis.
                            val combined = listOf(
                                "[当前聊天窗口文字]", prefs.getString("latest_text", "").orEmpty(),
                                "[屏幕 OCR，按左右位置标注]", text,
                                prefs.getString("latest_audio_text", "").orEmpty()
                            ).filter { it.isNotBlank() }.joinToString("\n")
                            val now = System.currentTimeMillis()
                            // OCR is a local supplement while browsing. Cloud analysis is only allowed
                            // when the user has focused the chat composer and the keyboard is visible.
                            if (prefs.getBoolean("compose_active", false) && now - lastOcrAnalysisAt >= 8_000L) {
                                lastOcrAnalysisAt = now
                                CoroutineScope(Dispatchers.IO).launch {
                                    if (!prefs.getBoolean("compose_active", false)) return@launch
                                    runCatching {
                                        DeepSeekClient.analyze(this@ScreenOcrService, combined.takeLast(9000), "reply")
                                    }.onSuccess { analysis ->
                                        if (prefs.getBoolean("compose_active", false)) {
                                            prefs.edit().putString("latest_analysis", analysis)
                                                .putString("suggestion_mode", "reply")
                                                .putLong("analysis_at", System.currentTimeMillis()).apply()
                                        }
                                    }
                                }
                            }
                        }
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
            override fun onStop() { stopSelf() }
        }, handler)
        virtualDisplay = projection?.createVirtualDisplay(
            "GrokSocialScreenOCR", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface, null, handler
        )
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
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        worker?.quitSafely()
        runCatching { recognizer.close() }
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putBoolean("manual_screen_recognition", false)
            .putString("ocr_state", "屏幕 OCR 已停止").apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
    }
}
