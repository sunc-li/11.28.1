package com.suncli.groksocial.v2

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.suncli.groksocial.accessibility.*

/** One explicit gesture, one foreground identity, no persisted approval. */
object OneShot {
    class Ticket(val target:FrameTarget,val area:ChatFrame.Area,val until:Long,
        val callback:(ChatFrame.Result)->Unit)
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var pending:Ticket?=null
    private var claimed=false
    @Synchronized fun request(target:FrameTarget,area:ChatFrame.Area,callback:(ChatFrame.Result)->Unit) {
        val t=Ticket(target,area,SystemClock.elapsedRealtime()+7500,callback)
        pending=t;claimed=false
        CaptureTrace.frame="waiting"
        main.postDelayed({finish(t,ChatFrame.Result("timeout"))},7500)
    }
    @Synchronized fun claim():Ticket? {
        val t=pending ?: return null
        if(claimed || SystemClock.elapsedRealtime()>t.until-4500)return null
        claimed=true
        return t
    }
    fun valid(t:Ticket)=pending===t && SystemClock.elapsedRealtime()<=t.until && ScreenReaderService.frameTarget()==t.target
    @Synchronized fun stop(){pending=null}
    fun finish(t:Ticket,result:ChatFrame.Result){
        main.post {
            if(pending!==t)return@post
            val safe=if(result.rows.isEmpty() || valid(t))result else ChatFrame.Result("changed")
            pending=null
            CaptureTrace.frame="${safe.reason} rows=${safe.rows.size}"
            t.callback(safe)
        }
    }
}
