package com.suncli.groksocial.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

/** Bundled on-device OCR and image class labels. No face recognition, identity or emotion scoring. */
object LocalVisualInsight {
    private const val MAX_DIMENSION = 1280
    private val translations = mapOf(
        "Food" to "食物", "Meal" to "餐食", "Restaurant" to "餐厅", "Coffee" to "咖啡",
        "Dog" to "狗", "Cat" to "猫", "Pet" to "宠物", "Flower" to "花", "Plant" to "植物",
        "Sky" to "天空", "Beach" to "海滩", "Nature" to "自然", "Car" to "汽车",
        "Mountain" to "山", "Building" to "建筑", "Text" to "文字", "Screenshot" to "截图",
        "Art" to "艺术图像", "Cartoon" to "卡通", "Person" to "人物", "Sports" to "运动")
    private suspend fun <T> Task<T>.waitForResult(): T = suspendCoroutine { c ->
        addOnCompleteListener { task ->
            if (task.isSuccessful) c.resume(task.result)
            else c.resumeWithException(task.exception ?: IllegalStateException("本机识别没有返回结果"))
        }
    }
    private fun scaled(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_DIMENSION) return bitmap
        val scale = MAX_DIMENSION.toDouble() / longest
        return Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).roundToInt().coerceAtLeast(1),
            (bitmap.height*scale).roundToInt().coerceAtLeast(1),true).also { if (it !== bitmap) bitmap.recycle() }
    }
    fun decodeSelectedImage(context: Context, uri: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width,info.size.height)
                if (longest > MAX_DIMENSION) {
                    val ratio=MAX_DIMENSION.toDouble()/longest
                    decoder.setTargetSize((info.size.width*ratio).roundToInt().coerceAtLeast(1),(info.size.height*ratio).roundToInt().coerceAtLeast(1))
                }
            }
        }
        val info = BitmapFactory.Options().apply { inJustDecodeBounds=true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,info) }
        require(info.outWidth > 0 && info.outHeight > 0)
        var sample=1
        while(maxOf(info.outWidth,info.outHeight)/sample>MAX_DIMENSION) sample*=2
        val options=BitmapFactory.Options().apply { inSampleSize=sample; inPreferredConfig=Bitmap.Config.ARGB_8888 }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
            ?: error("无法读取图片")
    }
    suspend fun inspectBitmap(bitmap: Bitmap): MediaEvidence = withContext(NonCancellable) {
        val image = InputImage.fromBitmap(bitmap,0)
        val textClient = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val labelClient = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.55f).build())
        try {
            val text = runCatching { textClient.process(image).waitForResult().text }.getOrDefault("")
            val labels = runCatching {
                labelClient.process(image).waitForResult().sortedByDescending { it.confidence }.take(8)
                    .map { (translations[it.text] ?: it.text) + "（候选 " + (it.confidence*100).roundToInt() + "%）" }
            }.getOrDefault(emptyList())
            MediaEvidence("图片",text.take(1600),labels)
        } finally {
            textClient.close(); labelClient.close(); bitmap.recycle()
        }
    }
    suspend fun image(context: Context,uri: Uri): MediaEvidence = withContext(Dispatchers.IO) {
        require(uri.scheme=="content") { "仅处理本机文件选择器授权的文件" }
        inspectBitmap(decodeSelectedImage(context,uri))
    }
    suspend fun video(context: Context,uri: Uri): MediaEvidence = withContext(Dispatchers.IO) {
        require(uri.scheme=="content") { "仅处理本机文件选择器授权的视频" }
        val retriever=MediaMetadataRetriever()
        try {
            retriever.setDataSource(context,uri)
            val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration>0L) { "无法读取视频时长" }
            val vw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
            val vh = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 640
            val ratio=(MAX_DIMENSION.toDouble()/maxOf(vw,vh).coerceAtLeast(1)).coerceAtMost(1.0)
            val frames=mutableListOf<MediaEvidence>()
            for (fraction in listOf(0.1,0.5,0.9)) {
                val at=(duration*1000*fraction).toLong()
                val bitmap=if (Build.VERSION.SDK_INT>=27) retriever.getScaledFrameAtTime(at,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    (vw*ratio).roundToInt().coerceAtLeast(1),(vh*ratio).roundToInt().coerceAtLeast(1))
                    else retriever.getFrameAtTime(at,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bitmap!=null) frames.add(inspectBitmap(scaled(bitmap)))
            }
            require(frames.isNotEmpty()) { "未能读取有效视频画面" }
            MediaEvidence("视频关键帧", frames.map { it.visibleText }.filter { it.isNotBlank() }.distinct().joinToString("\n").take(1800),
                frames.flatMap { it.labels }.distinct().take(12),"抽取${frames.size}张画面；未理解完整剧情、未分析音轨。")
        } finally { retriever.release() }
    }
}
