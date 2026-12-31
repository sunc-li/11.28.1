package com.suncli.groksocial

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.suncli.groksocial.ai.CoachReplyContract
import com.suncli.groksocial.ai.LocalAiEngine
import kotlinx.coroutines.*

/** Explicit, one-image local path. Does not read or update the live session. */
class ChatImageActivity : Activity() {
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var rows: LinearLayout
    private var revision = 0
    private fun label(value: String) {
        rows.addView(TextView(this).apply { text = value; textSize = 17f; setPadding(8,20,8,20) })
    }
    private fun button(value: String, action: () -> Unit) {
        rows.addView(Button(this).apply { text = value; isAllCaps = false; setOnClickListener { action() } })
    }
    private fun reset(message: String) {
        rows.removeAllViews()
        button("返回聊天") { finish() }
        button("选择一张聊天截图") {
            val open = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
            runCatching { startActivityForResult(open, 41) }.onFailure { label("没有可用的图片选择器") }
        }
        label(message)
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,60,32,48) }
        setContentView(ScrollView(this).apply { addView(rows) })
        reset("仅在本机识别所选图片，不调用云端，也不写入实时聊天。")
    }
    @Deprecated("System document picker")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request,result,data)
        if (request != 41 || result != RESULT_OK) return
        val uri = data?.data ?: return
        val token = ++revision
        reset("正在识别截图…")
        jobs.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
                    require(options.outWidth > 0 && options.outHeight > 0)
                    options.inJustDecodeBounds = false
                    while (maxOf(options.outWidth,options.outHeight) / options.inSampleSize > 3600) options.inSampleSize *= 2
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) } ?: error("图片无法解码")
                }
                val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                reader.process(InputImage.fromBitmap(bitmap,0)).addOnSuccessListener { resultText ->
                    if (token != revision || isDestroyed || isFinishing) return@addOnSuccessListener
                    val lines = resultText.textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.top ?: 0 }
                        .map { it.text.trim() }.filter { it.isNotEmpty() && it !in setOf("+","＋","发送","表情","按住说话") &&
                            !it.contains("验证码") && !it.contains("密码") }.takeLast(60)
                    reset(if (lines.isEmpty()) "没识别到文字，请换一张清晰截图" else "从新到旧排列。点选对方发来的那句话，确认后生成本地回复。")
                    lines.reversed().forEach { line ->
                        button(line) {
                            val selected = ++revision
                            reset("你选的对方消息：$line")
                            jobs.launch replyJob@{
                                val reply = runCatching { LocalAiEngine.analyze(this@ChatImageActivity, "对方："+line, useModel=false) }.getOrNull()
                                if (selected != revision || !isActive) return@replyJob
                                val choices = CoachReplyContract.replyOptions(reply.orEmpty())
                                if (choices.isEmpty()) label(reply ?: "本地分析失败，请重新选择")
                                choices.forEach { option -> button("复制 · $option") {
                                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("回复",option))
                                    Toast.makeText(this@ChatImageActivity,"已复制",Toast.LENGTH_SHORT).show()
                                } }
                            }
                        }
                    }
                }.addOnFailureListener {
                    if (token == revision && !isDestroyed) reset("本机识别失败，请换一张图片")
                }.addOnCompleteListener { reader.close(); bitmap.recycle() }
            } catch (e: Exception) {
                if (isActive && token == revision) reset("无法读取图片，请选择清晰的聊天截图")
            }
        }
    }
    override fun onDestroy() { revision++; jobs.cancel(); super.onDestroy() }
}
