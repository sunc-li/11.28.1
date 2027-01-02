package com.suncli.groksocial.capture

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.suncli.groksocial.accessibility.*
import com.suncli.groksocial.v2.OneShot

object ScopedRead {
    /** Recheck the foreground on the main thread before ML Kit and when returning its result. */
    fun process(t:OneShot.Ticket,bitmap:Bitmap,ocr:TextRecognizer,complete:()->Unit) {
        val front=t.target
        if(!OneShot.valid(t) || front.width!=bitmap.width || front.height!=bitmap.height ||
            front.bottom !in bitmap.height/3..bitmap.height){
            bitmap.recycle()
            OneShot.finish(t,ChatFrame.Result("changed-or-size"))
            complete()
            return
        }
        val clipped=Bitmap.createBitmap(bitmap,0,0,front.width,front.bottom)
        if(bitmap!==clipped)bitmap.recycle()
        try {
            ocr.process(InputImage.fromBitmap(clipped,0)).addOnSuccessListener { result->
                if(!OneShot.valid(t)){OneShot.finish(t,ChatFrame.Result("changed"));return@addOnSuccessListener}
                val lines=result.textBlocks.flatMap{it.lines}.mapNotNull { line->
                    val b=line.boundingBox ?: return@mapNotNull null
                    ChatFrame.Line(line.text,b.left,b.top,b.right,b.bottom)
                }
                val page=ChatFrame.evaluate(lines,front.width,front.bottom,t.area)
                val safe=page.rows.filter{ScreenReaderService.safeFrameText(it.substringAfter("："))}
                OneShot.finish(t,if(safe.isEmpty() && page.rows.isNotEmpty()) ChatFrame.Result("filtered") else page.copy(rows=safe))
            }.addOnFailureListener { OneShot.finish(t,ChatFrame.Result("ocr-error")) }
            .addOnCompleteListener{clipped.recycle();complete()}
        }catch(_:Exception){
            clipped.recycle();complete();OneShot.finish(t,ChatFrame.Result("ocr-error"))
        }
    }
}
