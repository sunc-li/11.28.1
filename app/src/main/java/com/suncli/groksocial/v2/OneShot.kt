package com.suncli.groksocial.v2

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** One explicit user gesture, one frame, no saved transcript and no cloud path. */
object OneShot {
    private val main=Handler(Looper.getMainLooper())
    private var ticket=0L
    private var until=0L
    private var claimed=false
    private var result:((List<String>)->Unit)?=null
    @Synchronized fun request(callback:(List<String>)->Unit) {
        val id=++ticket
        result=callback
        claimed=false
        until=SystemClock.elapsedRealtime()+2200
        main.postDelayed({finish(id,emptyList())},6500)
    }
    @Synchronized fun claim():Long {
        if(result==null||claimed||SystemClock.elapsedRealtime()>until)return 0
        claimed=true
        return ticket
    }
    @Synchronized fun stop(){ticket++;result=null}
    @Synchronized fun finish(id:Long,values:List<String>){
        if(id!=ticket)return
        val callback=result?:return
        result=null
        main.post{if(ticket==id)callback(values)}
    }
}
