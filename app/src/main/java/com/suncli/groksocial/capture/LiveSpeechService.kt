package com.suncli.groksocial.capture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.suncli.groksocial.ai.LocalAiEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

/** User-started speech recognition. Uses on-device ASR when the device provides it. */
class LiveSpeechService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var finalTranscript = ""
    private var retryDelay = 700L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            updateState("缺少麦克风权限，语音识别未启动")
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        active = true
        finalTranscript = getSharedPreferences("local_screen_context", MODE_PRIVATE)
            .getString("latest_audio_text", "").orEmpty()
        val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        if (!onDevice) {
            active = false
            updateState("此设备暂无本机离线语音识别；未启用云端语音，请使用文字。")
            stopSelf()
            return START_NOT_STICKY
        }
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        recognizer?.setRecognitionListener(this)
        updateState("麦克风监听中：设备端离线语音识别")
        startListening()
        return START_NOT_STICKY
    }

    private fun startListening() {
        if (!active) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { recognizer?.startListening(intent) }
            .onFailure { scheduleRetry(1200L) }
    }

    override fun onReadyForSpeech(params: android.os.Bundle?) { updateState("麦克风已开启，正在识别中文语音") }
    override fun onBeginningOfSpeech() { }
    override fun onRmsChanged(rmsdB: Float) { }
    override fun onBufferReceived(buffer: ByteArray?) { }
    override fun onEndOfSpeech() { }
    override fun onEvent(eventType: Int, params: android.os.Bundle?) { }

    override fun onPartialResults(partialResults: android.os.Bundle?) {
        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (partial.isNotBlank()) {
            val display = (finalTranscript + "\n" + partial).trim().takeLast(2200)
            val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
            prefs.edit().putString("latest_audio_partial", partial)
                .putString("latest_audio_analysis", "【实时语音识别】\n$display\n\n正在继续聆听…").apply()
        }
    }

    override fun onResults(results: android.os.Bundle?) {
        val result = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (result.isNotBlank()) {
            finalTranscript = (finalTranscript + "\n" + result).trim().takeLast(5000)
            val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
            prefs.edit().putString("latest_audio_text", finalTranscript)
                .putString("latest_audio_partial", "")
                .putLong("audio_at", System.currentTimeMillis()).apply()
            val contextText = listOf(
                prefs.getString("latest_text", "").orEmpty(),
                prefs.getString("latest_ocr_text", "").orEmpty(),
                "[语音转写] $finalTranscript"
            ).filter { it.isNotBlank() }.joinToString("\n")
            CoroutineScope(Dispatchers.IO).launch {
                // Speech recognition is a separate user-initiated flow. Keep its
                // analysis isolated from the floating chat coach's latest_analysis
                // state and do not upload voice transcripts through the chat cloud gate.
                runCatching { LocalAiEngine.analyze(this@LiveSpeechService, contextText.takeLast(6000)) }
                    .onSuccess { analysis -> prefs.edit().putString("latest_audio_analysis", analysis).apply() }
            }
        }
        retryDelay = 700L
        scheduleRetry(450L)
    }

    override fun onError(error: Int) {
        updateState("语音识别暂时中断（错误码 $error），正在尝试恢复")
        scheduleRetry(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1600L else retryDelay)
        retryDelay = (retryDelay * 2).coerceAtMost(6000L)
    }

    private fun scheduleRetry(delayMs: Long) {
        if (!active) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (active) {
                runCatching { recognizer?.cancel() }
                startListening()
            }
        }, delayMs)
    }

    private fun updateState(value: String) {
        getSharedPreferences("local_screen_context", MODE_PRIVATE).edit()
            .putString("speech_state", value).apply()
    }

    private fun startForegroundCompat() {
        val channel = "grok_live_speech"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "实时语音识别", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Grok Social 正在使用麦克风")
            .setContentText("语音识别已由你主动开启，可随时停止")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1110, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(1110, notification)
    }

    private fun stopListeningAndSelf() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        updateState("麦克风监听已停止")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.suncli.groksocial.STOP_LIVE_SPEECH"
    }
}
