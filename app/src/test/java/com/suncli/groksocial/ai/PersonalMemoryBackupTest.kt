package com.suncli.groksocial.ai

import org.junit.Assert.*
import org.junit.Test

class PersonalMemoryBackupTest {
    @Test fun backupRoundTripAndTamperReject() {
        val original = "私人的记忆内容".toByteArray(Charsets.UTF_8)
        val encoded = PersonalMemoryBackup.encrypt(original, "safe-test-password")
        assertArrayEquals(original, PersonalMemoryBackup.decrypt(encoded, "safe-test-password"))
        assertTrue(runCatching { PersonalMemoryBackup.decrypt(encoded, "wrong-password") }.isFailure)
        encoded[encoded.lastIndex] = (encoded.last().toInt() xor 1).toByte()
        assertTrue(runCatching { PersonalMemoryBackup.decrypt(encoded, "safe-test-password") }.isFailure)
    }
}
