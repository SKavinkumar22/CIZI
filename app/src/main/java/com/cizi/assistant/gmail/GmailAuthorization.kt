package com.cizi.assistant.gmail

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

/** Google Play services OAuth broker. CIZI does not store the short-lived bearer token. */
object GmailAuthorization {
    const val READ_ONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"

    fun request(context: Context, callback: (Result<AuthorizationOutcome>) -> Unit) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(READ_ONLY_SCOPE)))
            .build()
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) callback(Result.success(AuthorizationOutcome.NeedsUserAction(result.pendingIntent)))
                else callback(result.accessToken?.takeIf(String::isNotBlank)
                    ?.let { Result.success(AuthorizationOutcome.Token(it)) }
                    ?: Result.failure(IllegalStateException("Google did not return a Gmail access token.")))
            }
            .addOnFailureListener { callback(Result.failure(it)) }
    }

    fun revoke(context: Context, callback: (Result<Unit>) -> Unit) {
        val request = com.google.android.gms.auth.api.identity.RevokeAccessRequest.builder()
            .setScopes(listOf(Scope(READ_ONLY_SCOPE)))
            .build()
        Identity.getAuthorizationClient(context).revokeAccess(request)
            .addOnSuccessListener { callback(Result.success(Unit)) }
            .addOnFailureListener { callback(Result.failure(it)) }
    }
    fun fromIntent(context: Context, intent: Intent?): Result<String> = runCatching {
        requireNotNull(intent) { "Google authorization was cancelled." }
        val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(intent)
        require(!result.hasResolution()) { "Google authorization still needs user action." }
        result.accessToken?.takeIf(String::isNotBlank) ?: error("Google did not return a Gmail access token.")
    }
}

sealed interface AuthorizationOutcome {
    data class Token(val value: String) : AuthorizationOutcome
    data class NeedsUserAction(val pendingIntent: android.app.PendingIntent?) : AuthorizationOutcome
}
