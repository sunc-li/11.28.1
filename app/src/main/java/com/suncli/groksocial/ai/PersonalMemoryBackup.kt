package com.suncli.groksocial.ai

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-encrypted, versioned portable backup. The password is never stored. */
object PersonalMemoryBackup {
    private val header = "GSMEM1".toByteArray(Charsets.US_ASCII)
    const val MAX_BACKUP_BYTES = 12 * 1024 * 1024
    private const val ITERATIONS = 210_000
    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        require(password.length >= 8) { "备份密码至少8个字符。" }
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            key.fill(0)
            updateAAD(header)
        }
    }
    fun encrypt(data: ByteArray, password: String): ByteArray {
        require(data.size < MAX_BACKUP_BYTES - 64)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return header + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(data)
    }
    fun decrypt(backup: ByteArray, password: String): ByteArray {
        require(backup.size in 50..MAX_BACKUP_BYTES && backup.copyOfRange(0, 6).contentEquals(header)) { "无效的记忆备份文件。" }
        val salt = backup.copyOfRange(6, 22)
        val iv = backup.copyOfRange(22, 34)
        return cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(backup.copyOfRange(34, backup.size))
    }
}
