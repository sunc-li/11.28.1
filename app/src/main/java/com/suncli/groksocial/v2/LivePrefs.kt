package com.suncli.groksocial.v2

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.UUID

private val transient = setOf("latest_text","latest_analysis","latest_ocr_text","contact_display_name","idle_openers","image_openers","latest_visual_evidence","last_incoming_message","idle_shown_for","latest_playback_text","source_package","live_session")
private val memory = java.util.concurrent.ConcurrentHashMap<String,String>()
class LivePrefs(private val disk:SharedPreferences):SharedPreferences by disk {
    override fun getString(key:String?, defValue:String?):String? =
        if(key!=null && key in transient) memory[key] ?: defValue else disk.getString(key,defValue)
    override fun edit():SharedPreferences.Editor = Editor(disk.edit())
    private class Editor(val target:SharedPreferences.Editor):SharedPreferences.Editor by target {
        val changes=mutableMapOf<String,String?>()
        override fun putString(key:String?, value:String?)=apply {
            if(key!=null && key in transient) { changes[key]=value; target.remove(key) } else target.putString(key,value)
        }
        override fun putInt(key:String?,value:Int)=apply { target.putInt(key,value) }
        override fun putLong(key:String?,value:Long)=apply { target.putLong(key,value) }
        override fun putBoolean(key:String?,value:Boolean)=apply { target.putBoolean(key,value) }
        override fun putFloat(key:String?,value:Float)=apply { target.putFloat(key,value) }
        override fun remove(key:String?)=apply { if(key!=null) changes[key]=null;target.remove(key) }
        override fun clear()=apply { target.clear();transient.forEach{changes[it]=null} }
        private fun flush(){ changes.forEach{(k,v)->if(v==null)memory.remove(k) else memory[k]=v};changes.clear() }
        override fun apply(){ flush();target.apply() }
        override fun commit():Boolean {flush();return target.commit()}
    }
}
fun Context.livePrefs(): SharedPreferences = LivePrefs(getSharedPreferences("local_screen_context",0))

object Cards {
    fun db(c:Context)=c.getSharedPreferences("lianyu_v2",0)
    fun all(c:Context)=db(c).all.keys.filter{it.startsWith("card.")}.map{get(c,it.removePrefix("card."))}.sortedByDescending{it.optLong("updated")}
    fun get(c:Context,id:String)=runCatching { JSONObject(db(c).getString("card."+id,"{}")?:"{}") }.getOrDefault(JSONObject())
    fun save(c:Context,a:JSONObject) {
        if(a.optString("id").isBlank()) a.put("id",UUID.randomUUID().toString())
        if(!a.has("created")) a.put("created",System.currentTimeMillis())
        a.put("updated",System.currentTimeMillis())
        db(c).edit().putString("card."+a.getString("id"),a.toString()).apply()
    }
    fun event(c:Context,a:JSONObject,note:String) {
        val day=java.text.SimpleDateFormat("MM-dd HH:mm",java.util.Locale.CHINA).format(java.util.Date())
        a.put("timeline",(day+"  "+note.take(300)+"\n"+a.optString("timeline")).take(6000))
        save(c,a)
    }
    fun day()=java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.CHINA).format(java.util.Date())
    fun mood(c:Context)=db(c).getString("mood"+day(),"自然")?:"自然"
    @Volatile var bound=""
    @Volatile var session=""
    @Volatile var epoch=0
    fun switchTo(key:String) {
        if(session!=key){session=key;bound="";epoch++}
    }
    fun bind(id:String) {bound=id;epoch++}
    fun current(c:Context)=get(c,bound)
    fun options(c:Context,a:JSONObject,group:Boolean=false):Guidance.Options {
        val p=db(c)
        return Guidance.Options(minOf(p.getInt("scale",1),a.optInt("limit",2)),a.optInt("stage",0),
            a.optBoolean("adult") && a.optBoolean("private"),p.getBoolean("intimacy",true),
            p.getBoolean("risk",true),mood(c),a.optBoolean("paused"),group)
    }
    fun feedback(c:Context,action:String,reply:String) {
        val id=bound
        if(id.isBlank()) return
        val a=get(c,id)
        if(!a.has("id"))return
        a.put(action,a.optInt(action)+1)
        a.put("lastAction",action).put("lastHash",UUID.nameUUIDFromBytes(reply.toByteArray()).toString())
        if(action=="复制" && reply.length<17)a.put("short",a.optInt("short")+1)
        save(c,a)
    }
    fun cache(c:Context)=c.getSharedPreferences("lianyu_window_cache",0)
    fun prune(c:Context){
        val p=cache(c)
        val retention=db(c).getInt("days",0)
        if(retention==0){if(p.all.isNotEmpty())p.edit().clear().apply();return}
        val cutoff=System.currentTimeMillis()-retention*86400000L
        p.all.filterKeys{it.startsWith("time.")}.forEach{(key,at)->
            if((at as? Long ?:0L)<cutoff) p.edit().remove(key).remove(key.substringAfter("time.")).apply()
        }
    }
    fun remember(c:Context,s:ConversationSnapshot){
        if(s.person.isBlank()||s.person!=bound||db(c).getInt("days",0)==0)return
        val p=cache(c)
        val raw=s.rows.takeLast(12).joinToString("\n")
        if(raw!=p.getString(s.person,null))p.edit().putString(s.person,raw).putLong("time."+s.person,System.currentTimeMillis()).apply()
    }
    fun diagnostic(c:Context):String {
        val p=c.livePrefs()
        return listOf("恋语 2.0 · 诊断（不含聊天原文）","无障碍连接 "+com.suncli.groksocial.accessibility.ScreenReaderService.isConnected(),
            "窗口节点 "+p.getInt("nodeCount",0)+" · 无障碍候选 "+p.getInt("accessibility_message_candidates",0)+" · 截图候选 "+p.getInt("ocr_message_candidates",0),
            "消息 "+p.getInt("messageCount",0)+" · 未知 "+p.getInt("unknownCount",0),
            "截图授权 "+p.getBoolean("manual_screen_recognition",false)+" · 键盘 "+p.getBoolean("keyboard_visible",false),
            "分析代次 "+p.getInt("generation",0)+" · 本机首答 "+p.getLong("firstMs",0L)+" ms",
            "会话绑定 "+bound.isNotEmpty()+" · 云端开关 "+p.getBoolean("deepseek_enabled",false),
            com.suncli.groksocial.accessibility.CaptureTrace.summary(),
            "OCR 授权="+p.getBoolean("manual_screen_recognition",false)+" · 允许分析="+com.suncli.groksocial.accessibility.ScreenCaptureGate.allowsAnalysis()+" · 已绑定范围="+(com.suncli.groksocial.accessibility.ScreenReaderService.currentOcrScope()!=null),
            "最近状态 "+p.getString("analysis_state","空闲")).joinToString("\n")
    }
}
