package com.suncli.groksocial.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object CloudImagePolicy {
    fun allowed(cloudEnabled:Boolean, consent:Boolean, scheme:String?, mime:String?):Boolean =
        cloudEnabled && consent && scheme=="content" && mime?.startsWith("image/")==true
}
/** Explicit per-image confirmation only. No screen capture, automatic traffic or personal archive upload. */
object CloudImageInsight {
    suspend fun analyze(context:Context,uri:Uri,question:String,userConfirmed:Boolean):String=withContext(Dispatchers.IO){
        val prefs=context.getSharedPreferences("local_screen_context",Context.MODE_PRIVATE)
        require(CloudImagePolicy.allowed(prefs.getBoolean("deepseek_enabled",false),userConfirmed,uri.scheme,context.contentResolver.getType(uri))) { "需要先启用DeepSeek，并单独同意发送所选图片。" }
        val key=DeepSeekSettings.read(context) ?: error("未保存DeepSeek API Key")
        val bitmap=LocalVisualInsight.decodeSelectedImage(context,uri)
        val bytes=try{ByteArrayOutputStream().use{out->require(bitmap.compress(Bitmap.CompressFormat.JPEG,82,out));out.toByteArray()}}
            finally{bitmap.recycle()}
        require(bytes.size<=4*1024*1024){"图片压缩后仍过大"}
        val data="data:image/jpeg;base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP)
        val parts=JSONArray().put(JSONObject().put("type","text").put("text",
            "请基于图片可见内容回答用户问题：${question.take(300)}。区分可见文字、可能的梗与不确定推测，不识别私人身份、不推断他人好感或人格；最多两条自然交流建议。"))
            .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url",data)))
        val body=JSONObject().put("model","deepseek-flash").put("thinking",JSONObject().put("type","disabled"))
            .put("max_tokens",400).put("messages",JSONArray().put(JSONObject().put("role","user").put("content",parts)))
        // Re-check after decoding; the user may have disabled cloud access.
        require(prefs.getBoolean("deepseek_enabled",false)){"云端已关闭，未发送图片。"}
        val connection=URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection
        try{
            connection.requestMethod="POST";connection.connectTimeout=8000;connection.readTimeout=25000;connection.doOutput=true
            connection.setRequestProperty("Authorization","Bearer $key");connection.setRequestProperty("Content-Type","application/json")
            DeepSeekUsage.attempt(context)
            connection.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
            val code=connection.responseCode
            if(code !in 200..299) error("DeepSeek图像请求未成功（HTTP $code）；不会自动重试。")
            val result=connection.inputStream.bufferedReader(Charsets.UTF_8).use{JSONObject(it.readText())}
            DeepSeekUsage.success(context,result.optJSONObject("usage"))
            result.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.takeIf{it.isNotBlank()}
                ?: error("云端返回空结果")
        }finally{connection.disconnect()}
    }
}
