package com.suncli.groksocial.ai

import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** First-run, airplane-mode capable installation of the licensed model asset. */
object BundledModelInstaller {
    private val lock = Mutex()
    private const val ASSET = "models/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
    private const val SHA256 = "2df6821ec12702dafd33915e7a1a1adc7c4b053f3672fd9555dfaf3a114c4139"
    private const val PREFS = "local_model_install"

    fun defaultFile(context: Context): File = File(context.filesDir, "models/bundled-default.litertlm")
    fun isDisabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean("disabled", false)
    fun setDisabled(context: Context, disabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("disabled", disabled).apply()
    }

    suspend fun prepare(context: Context): File? = lock.withLock {
        withContext(Dispatchers.IO) {
            if (isDisabled(context)) return@withContext null
            val destination = defaultFile(context)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (destination.isFile && destination.length() > 0L && prefs.getString("verified_sha", "") == SHA256)
                return@withContext destination
            val input = try {
                context.assets.open(ASSET)
            } catch (_: FileNotFoundException) {
                return@withContext null
            }
            val temporary = File(destination.parentFile, "bundled-default.litertlm.installing")
            try {
                input.use { source ->
                    destination.parentFile?.mkdirs()
                    require((destination.parentFile?.usableSpace ?: 0L) >= 400L * 1024L * 1024L) {
                        "本机剩余存储不足，至少需要约400MB"
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val read = source.read(buffer)
                            if (read < 0) break
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                        }
                    }
                    val actual = digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
                    require(actual == SHA256) { "内置模型完整性校验失败，不会加载" }
                    Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    prefs.edit().putString("verified_sha", SHA256).apply()
                }
                destination
            } finally {
                temporary.delete()
            }
        }
    }
}
