package com.suncli.groksocial.overlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

/** Semi-transparent top panel; touches outside it pass through to the app underneath. */
class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var panel: LinearLayout? = null
    private var content: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("local_screen_context", MODE_PRIVATE)
            val result = prefs.getString("latest_analysis", null)
            val latestText = prefs.getString("latest_text", null)
            content?.text = when {
                !result.isNullOrBlank() -> result.take(650)
                !latestText.isNullOrBlank() -> "已识别聊天内容，正在整理建议…\n" + latestText.take(180)
                else -> "等待识别聊天消息…\n请保持无障碍服务已开启。"
            }
            handler.postDelayed(this, 700)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        startAsForegroundService()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val margin = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
            background = GradientDrawable().apply {
                setColor(0x66303038.toInt()) // about 60% transparent
                cornerRadius = 18 * density
                setStroke((1 * density).toInt(), 0x66FFFFFF)
            }
            elevation = 12 * density
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Grok Social · 聊天实时建议"
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, (38 * density).toInt(), 1f))
        val close = Button(this).apply {
            text = "×"
            textSize = 18f
            minWidth = (42 * density).toInt()
            setPadding(0, 0, 0, 0)
            setOnClickListener { stopSelf() }
        }
        header.addView(close, LinearLayout.LayoutParams((42 * density).toInt(), (38 * density).toInt()))
        root.addView(header)

        val hint = TextView(this).apply {
            text = "拖动标题栏移动 · 点击 × 关闭"
            textSize = 11f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(0, 0, 0, (6 * density).toInt())
        }
        root.addView(hint)

        content = TextView(this).apply {
            text = "等待识别聊天消息…"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            setLineSpacing(2f, 1.05f)
            maxLines = 7
        }
        root.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val windowParams = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - margin * 2,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (38 * density).toInt()
        }

        header.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var startX = 0
            private var startY = 0
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val lp = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startX = lp.x
                        startY = lp.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt()
                        val dy = (event.rawY - downY).toInt()
                        if (abs(dx) + abs(dy) > 8) {
                            lp.x = startX + dx
                            lp.y = (startY + dy).coerceAtLeast(0)
                            runCatching { windowManager?.updateViewLayout(root, lp) }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })

        params = windowParams
        panel = root
        try {
            windowManager?.addView(root, windowParams)
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit().putString("overlay_state", "running").apply()
        } catch (error: Exception) {
            panel = null
            getSharedPreferences("local_screen_context", MODE_PRIVATE).edit().putString("overlay_state", "error: ${error.javaClass.simpleName}: ${error.message}").apply()
            stopSelf()
            return
        }
        handler.post(refresh)
    }

    private fun startAsForegroundService() {
        val channelId = "grok_social_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "悬浮聊天助手", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "保持聊天分析悬浮面板运行" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Grok Social 正在运行")
            .setContentText("聊天分析悬浮面板已开启")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                1108, notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(1108, notification)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        panel?.let { view -> runCatching { windowManager?.removeView(view) } }
        panel = null
        content = null
        params = null
        windowManager = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
