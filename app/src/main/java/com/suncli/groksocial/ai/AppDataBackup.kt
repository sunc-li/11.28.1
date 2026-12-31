package com.suncli.groksocial.ai

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object AppDataBackupPolicy {
    /** Never archive provider secrets, transient screens, overlays, permissions or microphone state. */
    val stores=setOf("personal_agent_memory_v1","relationship_profile","relationship_journal",
        "relationship_discussion_progress","visible_chat_history_v1","grok_knowledge_library","lianyu_v2")
    fun permitted(name:String)=name in stores
    fun conflict(present:Any?, incoming:Any):Boolean=present!=null&&present!=incoming
}
object AppDataBackup {
    data class Preview(val stores:Int,val records:Int)
    private fun prefs(context:Context,name:String)=context.getSharedPreferences(name,Context.MODE_PRIVATE)
    private fun encoded(value:Any):JSONObject {
        val o=JSONObject()
        when(value){
            is String -> o.put("type","string").put("value",value)
            is Int -> o.put("type","int").put("value",value)
            is Long -> o.put("type","long").put("value",value)
            is Float -> o.put("type","float").put("value",value.toDouble())
            is Boolean -> o.put("type","boolean").put("value",value)
            is Set<*> -> { val a=JSONArray();value.forEach{ require(it is String);a.put(it) };o.put("type","set").put("value",a) }
            else -> error("不支持的资料类型")
        }
        return o
    }
    private fun decoded(o:JSONObject):Any = when(o.getString("type")){
        "string" -> o.getString("value")
        "int" -> o.getInt("value")
        "long" -> o.getLong("value")
        "float" -> o.getDouble("value").toFloat().also { require(it.isFinite()) }
        "boolean" -> o.getBoolean("value")
        "set" -> o.getJSONArray("value").let{ arr -> require(arr.length()<=5000);(0 until arr.length()).map{arr.getString(it)}.toSet() }
        else -> error("备份资料类型无效")
    }
    @Synchronized fun export(context:Context,password:String):ByteArray {
        val stores=JSONObject()
        AppDataBackupPolicy.stores.sorted().forEach { name ->
            val values=JSONObject()
            prefs(context,name).all.forEach{(key,value)->if(value!=null && (name!="lianyu_v2" || key.startsWith("card.")))values.put(key,encoded(value))}
            stores.put(name,values)
        }
        val root=JSONObject().put("format","grok-full-data-v1").put("stores",stores)
        return PersonalMemoryBackup.encrypt(root.toString().toByteArray(Charsets.UTF_8),password)
    }
    private fun read(file:ByteArray,password:String):Map<String,Map<String,Any>> {
        val root=JSONObject(PersonalMemoryBackup.decrypt(file,password).toString(Charsets.UTF_8))
        require(root.getString("format")=="grok-full-data-v1"){"不是完整资料备份"}
        val stores=root.getJSONObject("stores")
        val values=mutableMapOf<String,Map<String,Any>>()
        for(name in stores.keys()){
            require(AppDataBackupPolicy.permitted(name)){"备份含不支持的资料库"}
            val source=stores.getJSONObject(name)
            require(source.length()<=10000) {"资料项目过多"}
            val map=mutableMapOf<String,Any>()
            for(key in source.keys()){
                require(key.length in 1..300){"资料键无效"}
                val value=decoded(source.getJSONObject(key))
                if(name=="lianyu_v2"){
                    require(key.startsWith("card.") && value is String)
                    val card=JSONObject(value)
                    require(key=="card."+card.getString("id") && card.optInt("stage") in 0..4 && card.optInt("limit",2) in 0..2)
                }
                map[key]=value
            }
            values[name]=map
        }
        return values
    }
    fun preview(file:ByteArray,password:String):Preview {
        val stores=read(file,password)
        return Preview(stores.size,stores.values.sumOf{it.size})
    }
    @Synchronized fun restore(context:Context,file:ByteArray,password:String):Int {
        val incoming=read(file,password)
        // Validate and detect all conflicts before a write; intended for an empty/new installation.
        val newItems=incoming.mapValues{(name,values)->
            val existing=prefs(context,name).all
            require(values.none { (key,value) -> AppDataBackupPolicy.conflict(existing[key],value) }) {
                "本机已有不同资料（不会覆盖）。请保留现有资料或在干净的新安装中恢复。"
            }
            values.filterKeys{it !in existing}
        }
        val written=mutableListOf<Pair<String,Set<String>>>()
        try {
            newItems.forEach{(name,values)->
                val editor=prefs(context,name).edit()
                values.forEach{(key,value)->put(editor,key,value)}
                written.add(name to values.keys)
                require(editor.commit()){"资料恢复未成功"}
            }
        }catch(error:Throwable){
            written.forEach{(name,keys)-> val edit=prefs(context,name).edit();keys.forEach{edit.remove(it)};edit.commit()}
            throw error
        }
        return newItems.values.sumOf{it.size}
    }
    private fun put(editor:SharedPreferences.Editor,key:String,value:Any){
        when(value){
            is String->editor.putString(key,value)
            is Int->editor.putInt(key,value)
            is Long->editor.putLong(key,value)
            is Float->editor.putFloat(key,value)
            is Boolean->editor.putBoolean(key,value)
            is Set<*>->editor.putStringSet(key,value.map{it as String}.toSet())
            else->error("不支持的资料类型")
        }
    }
}
