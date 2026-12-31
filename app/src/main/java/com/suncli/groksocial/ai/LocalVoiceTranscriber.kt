package com.suncli.groksocial.ai

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Pinned offline Mandarin speech recognizer. No cloud service or implicit microphone fallback. */
object LocalVoiceTranscriber {
    const val ASSET = "models/vosk-model-small-cn-0.22.zip"
    const val MODEL_HASH = "3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba"
    private const val MODEL_DIR = "vosk-model-small-cn-0.22"
    @Synchronized fun modelPath(context: Context): File {
        val parent = File(context.filesDir,"speech-models")
        val final = File(parent,MODEL_DIR)
        val marker = File(final,".verified")
        if (marker.isFile && marker.readText()==MODEL_HASH && File(final,"am/final.mdl").isFile && File(final,"graph/Gr.fst").isFile) return final
        parent.mkdirs()
        require(parent.usableSpace>90L*1024*1024) { "离线语音模型至少需要90MB额外可用空间。" }
        val digest=MessageDigest.getInstance("SHA-256")
        context.assets.open(ASSET).use { input ->
            val buffer=ByteArray(64*1024)
            while(true) { val size=input.read(buffer); if(size<0) break; digest.update(buffer,0,size) }
        }
        val actual=digest.digest().joinToString(""){"%02x".format(it.toInt() and 0xff)}
        require(actual==MODEL_HASH) { "离线语音模型校验未通过。" }
        val staging=File(parent,"installing"); staging.deleteRecursively(); staging.mkdirs()
        try {
            ZipInputStream(context.assets.open(ASSET)).use { zip ->
                var total=0L
                while(true) {
                    val entry=zip.nextEntry ?: break
                    require(entry.name.startsWith("$MODEL_DIR/")) { "模型包含不明目录" }
                    val target=File(staging, entry.name)
                    require(target.canonicalPath.startsWith(staging.canonicalPath+File.separator)) { "模型包路径异常" }
                    if (entry.isDirectory) target.mkdirs() else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buf=ByteArray(64*1024)
                            while(true) { val n=zip.read(buf); if(n<0) break; total+=n
                                require(total<=100L*1024*1024) { "语音模型解压大小异常" }; out.write(buf,0,n)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val prepared=File(staging,MODEL_DIR)
            require(File(prepared,"am/final.mdl").isFile && File(prepared,"graph/Gr.fst").isFile && File(prepared,"conf/model.conf").isFile)
            File(prepared,".verified").writeText(MODEL_HASH)
            if(final.exists()) require(final.deleteRecursively()) { "旧语音模型无法替换" }
            require(prepared.renameTo(final)) { "无法保存语音模型" }
            return final
        } finally { staging.deleteRecursively() }
    }

    class Session(context: Context): AutoCloseable {
        private val model=Model(modelPath(context).absolutePath)
        private val recognizer=try { Recognizer(model,16000f) } catch(error: Throwable) { model.close(); throw error }
        private val parts=mutableListOf<String>()
        private fun parsed(raw:String,key:String)=runCatching{JSONObject(raw).optString(key).trim()}.getOrDefault("")
        fun accept(pcm:ShortArray):String {
            if(pcm.isEmpty()) return parts.joinToString(" ")
            if(recognizer.acceptWaveForm(pcm,pcm.size)) {
                parsed(recognizer.result,"text").takeIf{it.isNotBlank()}?.let(parts::add)
                return parts.joinToString(" ")
            }
            return (parts.joinToString(" ")+" "+parsed(recognizer.partialResult,"partial")).trim()
        }
        fun finish():String {
            parsed(recognizer.finalResult,"text").takeIf{it.isNotBlank()}?.let(parts::add)
            return parts.joinToString(" ").trim()
        }
        override fun close(){try{recognizer.close()}finally{model.close()}}
    }

    /** Explicit microphone session; caller controls stop. Bounded and local, never accesses playback. */
    suspend fun microphone(context: Context, keepGoing: () -> Boolean, onProgress: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        require(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { "没有麦克风权限。" }
        Session(context).use { session ->
            if (!keepGoing()) return@withContext ""
            val min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            require(min>0) { "无法开启本机麦克风" }
            @Suppress("MissingPermission")
            val recorder=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,6400))
            try {
                require(recorder.state==AudioRecord.STATE_INITIALIZED) { "麦克风不可用" }
                if(!keepGoing())return@withContext ""
                recorder.startRecording()
                val deadline=android.os.SystemClock.elapsedRealtime()+30_000L
                val buffer=ShortArray(1600)
                var speechSeen=false
                var quiet=0
                while(keepGoing() && android.os.SystemClock.elapsedRealtime()<deadline) {
                    currentCoroutineContext().ensureActive()
                    val n=recorder.read(buffer,0,buffer.size,AudioRecord.READ_NON_BLOCKING)
                    if(n<0)break
                    if(n==0) { kotlinx.coroutines.delay(25);continue }
                    val pcm=if(n==buffer.size) buffer else buffer.copyOf(n)
                    val avg=pcm.sumOf { kotlin.math.abs(it.toInt()).toLong() } / n
                    if(avg>180){speechSeen=true;quiet=0}else if(speechSeen)quiet+=n
                    onProgress(session.accept(pcm).takeLast(250))
                    if(speechSeen && quiet>16000*2)break
                }
                session.finish()
            } finally { runCatching{recorder.stop()};recorder.release() }
        }
    }

    suspend fun file(context:Context,uri:Uri,onProgress:(String)->Unit={}):MediaEvidence=withContext(Dispatchers.IO){
        require(uri.scheme=="content") { "仅允许用户主动选择的本机音频或视频" }
        val extractor=MediaExtractor()
        var codec:MediaCodec?=null
        try {
            extractor.setDataSource(context,uri,null)
            val track=(0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
            } ?: error("文件没有可读取的音轨")
            extractor.selectTrack(track)
            val inputFormat=extractor.getTrackFormat(track)
            val duration=if(inputFormat.containsKey(MediaFormat.KEY_DURATION)) inputFormat.getLong(MediaFormat.KEY_DURATION) else 0L
            require(duration<=120_000_000L){"请选择不超过2分钟的音频片段；长视频可先提取短片段。"}
            val mime=inputFormat.getString(MediaFormat.KEY_MIME) ?: error("音频格式未知")
            val decoder=MediaCodec.createDecoderByType(mime)
            codec=decoder
            decoder.configure(inputFormat,null,null,0);decoder.start()
            Session(context).use { session ->
                val info=MediaCodec.BufferInfo()
                var ended=false; var outputEnded=false; var fed=0
                val deadline=System.currentTimeMillis()+180_000L
                var rate=inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels=inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var resampler=PcmResampler(rate,channels)
                while(!outputEnded && fed<16000*120) {
                    currentCoroutineContext().ensureActive()
                    require(System.currentTimeMillis()<deadline){"本机音频解码超时"}
                    if(!ended) {
                        val index=decoder.dequeueInputBuffer(10_000)
                        if(index>=0) {
                            val input=decoder.getInputBuffer(index) ?: error("无法访问解码缓冲")
                            input.clear()
                            val size=extractor.readSampleData(input,0)
                            if(size<0){ decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);ended=true }
                            else { decoder.queueInputBuffer(index,0,size,extractor.sampleTime,0);extractor.advance() }
                        }
                    }
                    when(val index=decoder.dequeueOutputBuffer(info,10_000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val out=decoder.outputFormat
                            val encoding=if(out.containsKey(MediaFormat.KEY_PCM_ENCODING))out.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                            require(encoding==AudioFormat.ENCODING_PCM_16BIT){"此格式未输出16位PCM；请转换为普通音频格式后重试。"}
                            rate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            resampler=PcmResampler(rate,channels)
                        }
                        else -> if(index>=0) {
                            try {
                                if(info.size>0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0) {
                                    val buffer=decoder.getOutputBuffer(index) ?: error("无法读取解码结果")
                                    buffer.position(info.offset);buffer.limit(info.offset+info.size)
                                    val shorts=buffer.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val frames=shorts.remaining()/channels
                                    val data=ShortArray(frames*channels);shorts.get(data)
                                    val samples=resampler.convert(data)
                                    val remaining=(16000*120-fed).coerceAtLeast(0)
                                    val bounded=if(samples.size>remaining)samples.copyOf(remaining)else samples
                                    fed+=bounded.size
                                    val partial=session.accept(bounded)
                                    onProgress(partial.takeLast(180))
                                }
                                outputEnded=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
                            } finally { decoder.releaseOutputBuffer(index,false) }
                        }
                    }
                }
                val result=session.finish()
                MediaEvidence("离线音频转写",result.take(6000),emptyList(),
                    if(fed>=16000*120)"只转写前2分钟，未转写剩余部分。" else "本机中文语音模型转写，可能有错字；请核对，未判断谁说的话。")
            }
        } finally { runCatching{codec?.stop()};runCatching{codec?.release()};extractor.release() }
    }
}
