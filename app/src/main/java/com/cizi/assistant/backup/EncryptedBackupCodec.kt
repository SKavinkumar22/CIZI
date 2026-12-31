package com.cizi.assistant.backup

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable user-passphrase encryption; Android Keystore is deliberately not used so
 * a backup remains restorable after uninstall or on a replacement device. */
object EncryptedBackupCodec {
    private val magic = "CIZIBK01".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val ITERATIONS = 210_000
    private const val MAX_PLAIN = 10 * 1024 * 1024
    private const val MIN_PASSWORD = 12

    fun encrypt(plain: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.size in MIN_PASSWORD..128) { "Use a backup passphrase between 12 and 128 characters." }
        require(plain.size <= MAX_PLAIN) { "Backup is too large." }
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val key = derive(passphrase, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(magic)
            ByteArrayOutputStream().also { buffer ->
                DataOutputStream(buffer).use { out ->
                    out.write(magic); out.write(salt); out.write(iv); out.writeInt(plain.size)
                    out.write(cipher.doFinal(plain))
                }
            }.toByteArray()
        } finally { key.encoded?.fill(0) }
    }

    fun decrypt(encoded: ByteArray, passphrase: CharArray): ByteArray {
        require(passphrase.size in MIN_PASSWORD..128) { "Enter the backup passphrase (12?128 characters)." }
        require(encoded.size in (magic.size + SALT_BYTES + IV_BYTES + 4 + 16)..(MAX_PLAIN + 128)) { "Invalid backup size." }
        val headerSize = magic.size + SALT_BYTES + IV_BYTES + 4
        val input = ByteBuffer.wrap(encoded)
        val found = ByteArray(magic.size); input.get(found)
        require(found.contentEquals(magic)) { "This is not a supported CIZI backup." }
        val salt = ByteArray(SALT_BYTES); input.get(salt)
        val iv = ByteArray(IV_BYTES); input.get(iv)
        val declaredSize = input.int
        require(declaredSize in 0..MAX_PLAIN && encoded.size - headerSize >= 16) { "Invalid backup payload." }
        val encrypted = ByteArray(input.remaining()); input.get(encrypted)
        val key = derive(passphrase, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(magic)
            cipher.doFinal(encrypted).also { require(it.size == declaredSize) { "Backup length check failed." } }
        } finally { key.encoded?.fill(0) }
    }

    private fun derive(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, 256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") }
        finally { spec.clearPassword() }
    }
}
