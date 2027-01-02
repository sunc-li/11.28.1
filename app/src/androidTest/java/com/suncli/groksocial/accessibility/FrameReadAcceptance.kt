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
    /** Exercise the visible overlay and confirmation dialog. No projection or real screenshots. */
    @android.annotation.TargetApi(29)
    private fun overlay(runner:Instrumentation,expected:FrameTarget){
        val context=runner.targetContext
        val intent=android.content.Intent(context,com.suncli.groksocial.overlay.OverlayService::class.java)
        fun find(v:android.view.View,prefix:String):android.view.View? {
            if(!v.isShown)return null
            if(v is android.widget.TextView && v.text.startsWith(prefix))return v
            if(v is android.view.ViewGroup)for(i in 0 until v.childCount){
                find(v.getChildAt(i),prefix)?.let{return it}
            }
            return null
        }
        fun click(prefix:String){
            repeat(30){
                var clicked=false
                runner.runOnMainSync {
                    val view=android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .firstNotNullOfOrNull{find(it,prefix)} ?: return@runOnMainSync
                    val list=view.parent as? android.widget.ListView
                    clicked=if(list==null)view.performClick() else {
                        val index=list.getPositionForView(view)
                        list.performItemClick(view,index,list.getItemIdAtPosition(index))
                    }
                }
                if(clicked)return
                Thread.sleep(120)
            }
            error("overlay button unavailable: "+prefix+" "+CaptureTrace.summary())
        }
        context.startForegroundService(intent)
        try {
            Thread.sleep(900)
            click("确认聊天区")
            click("我确认是聊天页")
            var ticket:OneShot.Ticket?=null
            for(i in 1..22){
                Thread.sleep(100)
                runner.runOnMainSync{ticket=OneShot.claim()}
                if(ticket!=null)break
            }
            val t=requireNotNull(ticket){"overlay ticket: "+CaptureTrace.summary()}
            var valid=false
            runner.runOnMainSync{valid=OneShot.valid(t)}
            check(valid && t.target.pkg==expected.pkg && t.target.id==expected.id && t.area==ChatFrame.Area.AUTO){
                "overlay invalidated: "+CaptureTrace.summary()
            }
            android.util.Log.i("FrameQA","OVERLAY_CONFIRM_PASS")
        } finally { OneShot.stop();context.stopService(intent) }
    }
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
            if(w<540)for(scale in listOf(2,3,4)){
                val larger=Bitmap.createScaledBitmap(pixels,w*scale,h*scale,true)
                val trial=com.google.android.gms.tasks.Tasks.await(
                    ocr.process(com.google.mlkit.vision.common.InputImage.fromBitmap(larger,0)),15,TimeUnit.SECONDS)
                android.util.Log.i("FrameQA","fixture scale=$scale "+trial.text.replace("\n","|"))
                larger.recycle()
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
        if(android.os.Build.VERSION.SDK_INT>=29)overlay(runner,expected)
    }
}
