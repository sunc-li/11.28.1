package com.suncli.groksocial.ai

import android.content.Context
import org.json.JSONObject

/** Local observed API traffic, not a bill or price estimate. No keys, text, or media retained. */
object DeepSeekUsage {
    data class Snapshot(val attempts:Long,val successful:Long,val inputTokens:Long,val outputTokens:Long,val missingUsage:Long)
    private fun prefs(c:Context)=c.getSharedPreferences("local_deepseek_usage_v1",Context.MODE_PRIVATE)
    fun snapshot(c:Context):Snapshot{val p=prefs(c);return Snapshot(p.getLong("attempts",0),p.getLong("success",0),p.getLong("input",0),p.getLong("output",0),p.getLong("unknown",0))}
    @Synchronized fun attempt(c:Context){val p=prefs(c);p.edit().putLong("attempts",p.getLong("attempts",0)+1).apply()}
    @Synchronized fun success(c:Context,usage:JSONObject?){
        val p=prefs(c);val e=p.edit().putLong("success",p.getLong("success",0)+1)
        if(usage==null || !usage.has("prompt_tokens") || !usage.has("completion_tokens"))e.putLong("unknown",p.getLong("unknown",0)+1)
        else{
            e.putLong("input",p.getLong("input",0)+usage.optLong("prompt_tokens",0).coerceAtLeast(0))
            e.putLong("output",p.getLong("output",0)+usage.optLong("completion_tokens",0).coerceAtLeast(0))
        }
        e.apply()
    }
}
