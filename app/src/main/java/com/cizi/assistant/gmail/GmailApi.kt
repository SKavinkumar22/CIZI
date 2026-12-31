package com.cizi.assistant.gmail

import com.cizi.assistant.ai.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Bounded, read-only Gmail REST access. It fetches headers and provider snippets only; no mail body is requested. */
fun interface GmailTransport {
    fun get(url: String, accessToken: String): String
}

class GmailFailure(val kind: Kind, val safeMessage: String, val status: Int? = null) : IOException(safeMessage) {
    enum class Kind { REAUTH_REQUIRED, API_DISABLED_OR_SCOPE, RATE_LIMITED, NETWORK, MALFORMED_RESPONSE, SERVER }
}

data class GmailInboxResult(val messages: List<MailItem>, val scannedCount: Int, val unreadEstimate: Int)

class GmailApiClient(private val transport: GmailTransport = UrlConnectionGmailTransport()) {
    fun fetchUnread(accessToken: String, max: Int = 20): GmailInboxResult {
        require(accessToken.isNotBlank())
        require(max in 1..30)
        val query = URLEncoder.encode("is:unread in:inbox", StandardCharsets.UTF_8.name())
        val root = parseObject(transport.get("https://gmail.googleapis.com/gmail/v1/users/me/messages?q=$query&maxResults=$max", accessToken))
        val refs = (root["messages"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.get("id") as? String }.orEmpty()
        val estimate = (root["resultSizeEstimate"] as? Number)?.toInt()?.coerceAtLeast(refs.size) ?: refs.size
        val rows = refs.take(max).map { id -> message(id, parseObject(transport.get(
            "https://gmail.googleapis.com/gmail/v1/users/me/messages/${encodePath(id)}?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date", accessToken
        ))) }
        return GmailInboxResult(rows, rows.size, estimate)
    }

    private fun message(id: String, value: Map<String, Any?>): MailItem {
        val payload = value["payload"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val headers = payload["headers"] as? List<*> ?: emptyList<Any>()
        fun header(name: String): String = headers.asSequence().mapNotNull { it as? Map<*, *> }
            .firstOrNull { (it["name"] as? String)?.equals(name, true) == true }?.get("value") as? String ?: ""
        val from = header("From").take(240)
        val domain = EMAIL.find(from)?.groupValues?.getOrNull(1)?.substringAfterLast('@')?.lowercase().orEmpty()
        val official = OfficialSenderPolicy.isVerifiedEmployerDomain(domain)
        val snippet = (value["snippet"] as? String).orEmpty().take(420)
        val received = (value["internalDate"] as? String)?.toLongOrNull() ?: 0L
        val unread = (value["labelIds"] as? List<*>)?.contains("UNREAD") ?: true
        return MailItem(id.take(128), from, header("Subject").take(300).ifBlank { "(no subject)" }, snippet, received, official, unread)
    }

    private fun parseObject(json: String): Map<String, Any?> = try {
        Json.parse(json) as? Map<String, Any?> ?: throw IllegalArgumentException()
    } catch (_: Exception) {
        throw GmailFailure(GmailFailure.Kind.MALFORMED_RESPONSE, "Gmail returned an unreadable response.")
    }

    private fun encodePath(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    private companion object { val EMAIL = Regex("<([^<>\\s]+@[^<>\\s]+)>") }
}

object OfficialSenderPolicy {
    private val employerDomains = setOf("accenture.com")
    fun isVerifiedEmployerDomain(domain: String): Boolean = employerDomains.any { domain == it || domain.endsWith(".$it") }
}

private class UrlConnectionGmailTransport : GmailTransport {
    override fun get(url: String, accessToken: String): String {
        val connection = try { URL(url).openConnection() as HttpURLConnection }
        catch (_: Exception) { throw GmailFailure(GmailFailure.Kind.NETWORK, "Could not connect to Gmail.") }
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status !in 200..299) {
                val kind = when (status) {
                    401 -> GmailFailure.Kind.REAUTH_REQUIRED
                    403 -> GmailFailure.Kind.API_DISABLED_OR_SCOPE
                    429 -> GmailFailure.Kind.RATE_LIMITED
                    in 500..599 -> GmailFailure.Kind.SERVER
                    else -> GmailFailure.Kind.NETWORK
                }
                val message = when (kind) {
                    GmailFailure.Kind.REAUTH_REQUIRED -> "Gmail authorization expired. Connect again."
                    GmailFailure.Kind.API_DISABLED_OR_SCOPE -> "Gmail API access is unavailable. Check API setup and read-only permission."
                    GmailFailure.Kind.RATE_LIMITED -> "Gmail asked CIZI to wait before trying again."
                    GmailFailure.Kind.SERVER -> "Gmail is temporarily unavailable."
                    else -> "Gmail request failed (HTTP $status)."
                }
                throw GmailFailure(kind, message, status)
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (error: GmailFailure) {
            throw error
        } catch (_: Exception) {
            throw GmailFailure(GmailFailure.Kind.NETWORK, "Gmail request failed because of a network problem.")
        } finally {
            connection.disconnect()
        }
    }
}

/** Stores only a local connection marker; OAuth bearer tokens and email content are never persisted. */
class GmailAccountStore(context: android.content.Context) {
    private val prefs = context.applicationContext.getSharedPreferences("gmail_account_v1", android.content.Context.MODE_PRIVATE)
    fun isVerified(): Boolean = prefs.getBoolean("api_verified", false)
    fun setVerified(value: Boolean) { prefs.edit().putBoolean("api_verified", value).apply() }
}