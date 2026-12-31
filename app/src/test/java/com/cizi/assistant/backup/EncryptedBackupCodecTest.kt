package com.cizi.assistant.backup

import org.junit.Assert.*
import org.junit.Test

class EncryptedBackupCodecTest {
    @Test fun encryptedBackupRoundTripsWithPassphrase() {
        val plain = "synthetic CIZI backup payload".toByteArray()
        val file = EncryptedBackupCodec.encrypt(plain, "synthetic-safe-passphrase".toCharArray())
        assertFalse(file.toString(Charsets.ISO_8859_1).contains("synthetic CIZI backup payload"))
        assertArrayEquals(plain, EncryptedBackupCodec.decrypt(file, "synthetic-safe-passphrase".toCharArray()))
    }
    @Test fun wrongPassphraseAndTamperingAreRejected() {
        val file = EncryptedBackupCodec.encrypt("synthetic".toByteArray(), "synthetic-safe-passphrase".toCharArray())
        assertTrue(runCatching { EncryptedBackupCodec.decrypt(file, "another-wrong-passphrase".toCharArray()) }.isFailure)
        file[file.lastIndex] = (file.last().toInt() xor 1).toByte()
        assertTrue(runCatching { EncryptedBackupCodec.decrypt(file, "synthetic-safe-passphrase".toCharArray()) }.isFailure)
    }
    @Test fun shortPassphrasesAndUnsupportedHeadersAreRejected() {
        assertTrue(runCatching { EncryptedBackupCodec.encrypt(byteArrayOf(1), "short".toCharArray()) }.isFailure)
        assertTrue(runCatching { EncryptedBackupCodec.decrypt(byteArrayOf(1,2,3), "long-enough-passphrase".toCharArray()) }.isFailure)
    }
}
