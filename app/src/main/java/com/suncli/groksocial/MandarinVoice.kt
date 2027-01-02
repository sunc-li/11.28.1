package com.suncli.groksocial

import ai.onnxruntime.*
import android.content.Context
import android.icu.text.Transliterator
import android.os.Build
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/** Offline CPU synthesis. Only called on a worker. PCM is never saved. */
object MandarinVoice {
    private val env by lazy { OrtEnvironment.getEnvironment() }
    private var session:OrtSession?=null
    private val initials="zh ch sh b p m f d t n l g k h j q x r z c s".split(" ")
    private val special=mapOf("yi" to "i","yin" to "in","ying" to "ing","you" to "iu",
        "wu" to "u","wei" to "ui","wen" to "un","weng" to "ueng")
    // Adapted from the K2 Tiny Voca Mandarin symbol conventions; see bundled NOTICE.
    private fun phones(text:String,dict:List<String>):LongArray {
        require(Build.VERSION.SDK_INT>=29)
        val han=Transliterator.getInstance("Han-Latin")
        val words=text.map { if(it in '0'..'9')"零一二三四五六七八九"[it-'0'] else it }.joinToString("")
        val syllables=Normalizer.normalize(han.transliterate(words),Normalizer.Form.NFD)
            .lowercase().replace("u\u0308","v")
        val units=Regex("[a-z\u0300-\u036f]+|[，。！？；、,.!?;]").findAll(syllables)
        val out=mutableListOf("<bos>")
        var previous=-1
        for(m in units){
            val raw=m.value
            val body=raw.filter{it in 'a'..'z'}
            if(body.isEmpty()){
                out+=when(raw) {"！","!"->"!";"？","?"->"?";"。","."->".";else->","}
                previous=-1
                continue
            }
            val tone=when {
                '\u0304' in raw->1
                '\u0301' in raw->2
                '\u030c' in raw->3
                '\u0300' in raw->4
                else->5
            }
            val initial=initials.firstOrNull{body.startsWith(it)}.orEmpty()
            val tail=body.drop(initial.length)
            val final=special[body] ?: when {
                body.startsWith("yu")->"v"+body.drop(2)
                body.startsWith("y")->"i"+body.drop(1)
                body.startsWith("w")->"u"+body.drop(1)
                initial in listOf("j","q","x") && tail.startsWith("u")->"v"+tail.drop(1)
                else->tail
            }
            val token=final+tone
            if(token !in dict)continue
            if(tone==3 && previous>=0 && out[previous].endsWith("3"))out[previous]=out[previous].dropLast(1)+"2"
            if(initial.isNotEmpty())out+=initial
            out+=token
            previous=out.lastIndex
        }
        require(out.any{it.last().isDigit()})
        if(out.last().last().isDigit())out+="."
        out+="<eos>"
        return out.map{dict.indexOf(it).toLong()}.toLongArray()
    }

    @Synchronized fun render(context:Context,text:String):ShortArray {
        require(text.length<=90)
        val meta=context.assets.open("mandarin/config.json").bufferedReader().use{JSONObject(it.readText())}
        val symbols=meta.getJSONArray("symbols")
        val ids=phones(text,List(symbols.length()){symbols.getString(it)})
        val engine=session ?: OrtSession.SessionOptions().use { options->
            options.setIntraOpNumThreads(2)
            context.assets.open("mandarin/fp32.onnx").use { env.createSession(it.readBytes(),options) }
        }.also {session=it}
        val random=java.util.Random(42L)
        val noise=FloatArray(meta.getInt("max_frames")*meta.getInt("hop")) {random.nextGaussian().toFloat()}
        val tensors=mutableMapOf<String,OnnxTensor>()
        try {
            fun put(name:String,value:Any){tensors[name]=OnnxTensor.createTensor(env,value)}
            put("tokens",arrayOf(ids));put("stress",arrayOf(LongArray(ids.size)))
            put("voice",longArrayOf(0));put("speed",floatArrayOf(1f))
            put("pitch_shift",floatArrayOf(0f));put("pitch_range",floatArrayOf(1f))
            put("noise",arrayOf(noise))
            engine.run(tensors).use { result->
                val data=(result.get("audio").get() as OnnxTensor).floatBuffer
                val samples=FloatArray(data.remaining());data.get(samples)
                val peak=samples.maxOf{abs(it)}
                require(peak.isFinite() && peak>0.001f && samples.size>=1200)
                val scale=29000f/peak.coerceAtLeast(0.35f)
                return ShortArray(samples.size){(samples[it]*scale).toInt().toShort()}
            }
        } finally {tensors.values.forEach {it.close()}}
    }
}
