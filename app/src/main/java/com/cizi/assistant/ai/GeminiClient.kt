package com.cizi.assistant.ai

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.cizi.assistant.security.Policy
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

/** Android Keystore-backed AES-GCM. No plaintext or alternate storage fallback is used. */
// Direct commit() results are checked to avoid reporting a saved key when persistence failed.
@SuppressLint("UseKtx")
class EncryptedCredentialStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("gemini_secure", Context.MODE_PRIVATE)
    private val alias = "cizi.gemini.aesgcm.v1"

    @Synchronized fun save(raw: String) {
        val value = raw.trim()
        require(value.length in 20..512) { "API key length is invalid" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        check(prefs.edit()
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .commit()) { "Secure credential storage failed" }
    }

    @Synchronized fun load(): String? {
        val ivText = prefs.getString("iv", null) ?: return null
        val encryptedText = prefs.getString("ciphertext", null) ?: return null
        val iv = Base64.decode(ivText, Base64.NO_WRAP)
        val encrypted = Base64.decode(encryptedText, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
    }

    @Synchronized fun delete() {
        check(prefs.edit().clear().commit()) { "Secure credential deletion failed" }
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    fun hasCredential(): Boolean = prefs.contains("ciphertext")

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}

@SuppressLint("UseKtx")
class GeminiConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("gemini_settings", Context.MODE_PRIVATE)
    var model: String
        get() = GeminiProtocol.safeModel(prefs.getString("model", GeminiProtocol.DEFAULT_MODEL).orEmpty())
        set(value) { prefs.edit().putString("model", GeminiProtocol.safeModel(value)).apply() }
    var consented: Boolean
        get() = prefs.getBoolean("transmission_consent", false)
        set(value) { prefs.edit().putBoolean("transmission_consent", value).apply() }
    val requestCount: Int get() = prefs.getInt("request_count", 0)
    val successCount: Int get() = prefs.getInt("success_count", 0)
    @Synchronized fun requestStarted() { prefs.edit().putInt("request_count", requestCount + 1).apply() }
    val lastApiMillis: Long get() = prefs.getLong("last_api_millis", -1)
    @Synchronized fun requestSucceeded(apiMillis: Long) {
        prefs.edit().putInt("success_count", successCount + 1).putLong("last_api_millis", apiMillis).apply()
    }
    @Synchronized fun resetUsage() { prefs.edit().remove("request_count").remove("success_count").remove("last_api_millis").apply() }
}

/** One in-flight request at a time; cancellation disconnects the actual HTTPS call. */
class GeminiClient(private val context: Context) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "cizi-gemini").apply { isDaemon = true }
    }
    private val active = AtomicReference<HttpsURLConnection?>(null)
    private var future: Future<*>? = null
    private var requestGeneration = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    @Synchronized fun isBusy(): Boolean = future?.isDone == false

    @Synchronized fun request(key: String?, model: String, turns: List<ChatTurn>, name: String,
                              countUsage: (() -> Unit)? = null,
                              countSuccess: ((Long) -> Unit)? = null,
                              onProcessing: (() -> Unit)? = null,
                              onResult: (AiResult) -> Unit): Boolean {
        if (future?.isDone == false) return false
        if (!Policy.foregroundGeminiAllowed) { main.post { onResult(AiResult.Failure(AiFailure.PERMISSION)) }; return true }
        if (key.isNullOrBlank()) { main.post { onResult(AiResult.Failure(AiFailure.MISSING_KEY)) }; return true }
        if (!hasNetwork()) { main.post { onResult(AiResult.Failure(AiFailure.OFFLINE)) }; return true }
        val selectedModel = GeminiProtocol.safeModel(model)
        val body = try { GeminiProtocol.requestJson(turns, name) }
        catch (_: IllegalArgumentException) { main.post { onResult(AiResult.Failure(AiFailure.EMPTY_RESPONSE)) }; return true }
        val generation = ++requestGeneration
        future = executor.submit {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = execute(key, selectedModel, body, countUsage) {
                main.post { if (generation == requestGeneration) onProcessing?.invoke() }
            }
            if (result is AiResult.Success) countSuccess?.invoke(android.os.SystemClock.elapsedRealtime() - start)
            main.post { if (generation == requestGeneration) onResult(result) }
        }
        return true
    }

    @Synchronized fun cancel(): Boolean {
        requestGeneration++
        val current = future ?: return false
        if (current.isDone) return false
        current.cancel(true)
        active.getAndSet(null)?.disconnect()
        return true
    }

    fun close() {
        cancel()
        executor.shutdownNow()
    }

    private fun execute(key: String, model: String, body: String, countUsage: (() -> Unit)?, onProcessing: () -> Unit): AiResult {
        var attempt = 0
        while (attempt < 2) {
            if (Thread.currentThread().isInterrupted) return AiResult.Failure(AiFailure.CANCELLED)
            var connection: HttpsURLConnection? = null
            try {
                val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                connection = (endpoint.openConnection() as HttpsURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 12_000
                    readTimeout = 30_000
                    doOutput = true
                    useCaches = false
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }
                active.set(connection)
                if (Thread.currentThread().isInterrupted) return AiResult.Failure(AiFailure.CANCELLED)
                if (attempt == 0) countUsage?.invoke()
                connection.outputStream.use { stream -> stream.write(body.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.use { readBounded(it, 256_000) }.orEmpty()
                onProcessing()
                if (GeminiProtocol.shouldRetry(status, attempt) && !Thread.currentThread().isInterrupted) {
                    attempt++
                    Thread.sleep(GeminiProtocol.retryDelaySeconds(retryAfter?.toString()) * 1_000L)
                    continue
                }
                return GeminiProtocol.response(status, response)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return AiResult.Failure(AiFailure.CANCELLED)
            } catch (_: SocketTimeoutException) {
                return AiResult.Failure(AiFailure.TIMEOUT)
            } catch (_: SecurityException) {
                return AiResult.Failure(AiFailure.INVALID_KEY)
            } catch (_: IOException) {
                return if (!hasNetwork()) AiResult.Failure(AiFailure.OFFLINE) else AiResult.Failure(AiFailure.NETWORK)
            } catch (_: Exception) {
                return AiResult.Failure(AiFailure.UNKNOWN)
            } finally {
                if (active.get() === connection) active.compareAndSet(connection, null)
                connection?.disconnect()
            }
        }
        return AiResult.Failure(AiFailure.SERVER)
    }

    private fun readBounded(stream: InputStream, limit: Int): String {
        val output = ByteArrayOutputStream(minOf(limit, 8_192))
        val buffer = ByteArray(4_096)
        var total = 0
        while (total < limit) {
            val count = stream.read(buffer, 0, minOf(buffer.size, limit - total))
            if (count < 0) break
            output.write(buffer, 0, count); total += count
        }
        return output.toString("UTF-8")
    }

    @Suppress("DEPRECATION")
    fun hasNetwork(): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) { true }
    }
}
