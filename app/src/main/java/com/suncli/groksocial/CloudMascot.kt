package com.suncli.groksocial

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.sin

/** Original cloud mascot. Animation indicates a real analysis state, never a fake waiting timer. */
class CloudMascotView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloud = Path().apply {
        moveTo(31f, 74f)
        cubicTo(18f, 74f, 14f, 66f, 17f, 57f)
        cubicTo(19f, 47f, 24f, 43f, 33f, 43f)
        cubicTo(36f, 28f, 48f, 22f, 59f, 27f)
        cubicTo(68f, 30f, 72f, 35f, 74f, 43f)
        cubicTo(87f, 42f, 94f, 50f, 94f, 61f)
        cubicTo(94f, 70f, 86f, 75f, 76f, 75f)
        close()
    }
    var thinking: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                contentDescription = if (value) "小云朵正在分析" else "小云朵已就绪"
                invalidate()
            }
        }
    var organizing: Boolean = false
        set(value) { if (field != value) { field = value; contentDescription = if (value) "小云正在整理历史" else if (thinking) "小云朵正在分析" else "小云朵已就绪"; invalidate() } }
    private var celebrationUntil = 0L
    fun celebrate() { celebrationUntil = SystemClock.uptimeMillis() + 1100L; invalidate() }
    init { contentDescription = "小云朵已就绪" }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val unit = minOf(width, height) / 108f
        if (unit <= 0f) return
        val t = SystemClock.uptimeMillis()
        val dancing = t < celebrationUntil
        val progress = t / (if (dancing) 115.0 else if (thinking || organizing) 470.0 else 1100.0)
        val bob = (sin(progress) * (if (dancing) 5.0 else if (thinking || organizing) 4.0 else 1.4)).toFloat()
        val blinkPeriod = if (thinking) 2400L else 4700L
        val blink = if (t % blinkPeriod < 150L) 1.1f else 4.6f
        canvas.save()
        canvas.translate((width - 108f * unit) / 2f, (height - 108f * unit) / 2f)
        canvas.scale(unit, unit)
        paint.color = 0xff26304d.toInt()
        canvas.drawRoundRect(5f, 5f, 103f, 103f, 27f, 27f, paint)
        canvas.save()
        canvas.translate(0f, bob)
        if (dancing) canvas.rotate((sin(progress) * 7.0).toFloat(),54f,54f)
        paint.color = 0xffdbeeff.toInt()
        canvas.drawPath(cloud, paint)
        paint.color = 0xff273453.toInt()
        canvas.drawOval(38f, 53f - blink, 46f, 53f + blink, paint)
        canvas.drawOval(62f, 53f - blink, 70f, 53f + blink, paint)
        paint.color = 0xfff3b8c9.toInt()
        canvas.drawOval(30f, 60f, 39f, 64f, paint)
        canvas.drawOval(69f, 60f, 78f, 64f, paint)
        canvas.restore()
        if (organizing) {
            paint.color = 0xffbce3ff.toInt()
            canvas.drawRoundRect(32f,85f,76f,90f,2f,2f,paint)
            paint.color = 0xff5a9aca.toInt()
            val scan = ((t / 20L) % 34L).toFloat()
            canvas.drawRoundRect(32f+scan,85f,42f+scan,90f,2f,2f,paint)
        } else if (thinking) {
            for (i in 0..2) {
                paint.color = 0xffbce3ff.toInt()
                paint.alpha = if (i == ((t / 240L) % 3L).toInt()) 255 else 90
                canvas.drawCircle(43f + 11f * i, 88f, 2.8f, paint)
            }
            paint.alpha = 255
        }
        canvas.restore()
        if (isAttachedToWindow && isShown && windowVisibility == VISIBLE) postInvalidateDelayed(if (thinking || organizing || dancing) 80L else 160L)
    }
}

@Composable
fun ThinkingCloud(thinking: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AndroidView(factory = { CloudMascotView(it) }, update = { it.thinking = thinking }, modifier = Modifier.size(52.dp))
        Text(label)
    }
}
