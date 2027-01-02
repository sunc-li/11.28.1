package com.suncli.groksocial.accessibility

import android.app.Instrumentation
import android.graphics.*
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.suncli.groksocial.capture.ScopedRead
import com.suncli.groksocial.v2.OneShot
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** ML Kit and production ticket/gate path with generated pixels only. Never screenshots user data. */
object FrameReadAcceptance {
    fun run(runner:Instrumentation) {
        var target:FrameTarget?=null
        runner.runOnMainSync{target=ScreenReaderService.frameTarget()}
        val expected=requireNotNull(target){"No eligible fixture window: "+CaptureTrace.summary()}
        check(expected.pkg=="com.tencent.mm")
        val ocr=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val w=expected.width
            val h=expected.bottom
            val frame=Bitmap.createBitmap(w,expected.height,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(frame)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.BLACK;textSize=w*.045f}
            canvas.drawColor(Color.WHITE)
            canvas.drawText("测试会话",w*.4f,h*.10f,paint)
            canvas.drawText("今天吃什么",w*.09f,h*.35f,paint)
            canvas.drawText("一起吃饭吧",w*.63f,h*.56f,paint)
            canvas.drawText("发送",w*.82f,h*.93f,paint)
            val pixels=Bitmap.createBitmap(frame,0,0,w,h)
            val raw=com.google.android.gms.tasks.Tasks.await(
                ocr.process(com.google.mlkit.vision.common.InputImage.fromBitmap(pixels,0)),15,TimeUnit.SECONDS)
            raw.textBlocks.flatMap{it.lines}.forEach { line->
                val box=requireNotNull(line.boundingBox)
                val side=MessageAttribution.classify(box.left,box.right,w).sender
                android.util.Log.i("FrameQA","fixture width=$w $box $side [${line.text}]")
            }
            if(pixels!==frame)pixels.recycle()
            val q=LinkedBlockingQueue<ChatFrame.Result>()
            runner.runOnMainSync {
                OneShot.request(expected,ChatFrame.Area.AUTO){q.offer(it)}
                val ticket=requireNotNull(OneShot.claim())
                check(OneShot.claim()==null)
                ScopedRead.process(ticket,frame,ocr){}
            }
            val result=requireNotNull(q.poll(10,TimeUnit.SECONDS))
            android.util.Log.i("FrameQA","fixture rows="+result.rows)
            check(result.rows.any{it.startsWith("对方：") && it.contains("今天")} &&
                result.rows.any{it.startsWith("我：") && it.contains("吃饭")}){"ML gate: "+CaptureTrace.summary()}
            check(!CaptureTrace.summary().contains("吃饭"))
            android.util.Log.i("FrameQA","FRAME_OCR_PASS "+CaptureTrace.summary())
        } finally {ocr.close()}
    }
}
