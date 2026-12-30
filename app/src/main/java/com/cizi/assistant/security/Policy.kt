package com.cizi.assistant.security

object Policy {
    // General/background integrations remain denied; only the explicit Phase 9.4
    // user-initiated Gemini connection is permitted.
    const val networkAllowed = false
    const val foregroundGeminiAllowed = true
    const val microphoneAllowed = false
    fun name(input: String) = input.trim().take(32)
}
