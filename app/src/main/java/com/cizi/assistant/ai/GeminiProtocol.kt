package com.cizi.assistant.ai

data class ChatTurn(val role: String, val text: String)

enum class AiFailure {
    OFFLINE, MISSING_KEY, CREDENTIAL_STORAGE, INVALID_KEY, RATE_LIMITED, TIMEOUT, SERVER, PERMISSION,
    SAFETY_BLOCKED, EMPTY_RESPONSE, MALFORMED_RESPONSE, CANCELLED, NETWORK, UNKNOWN
}

sealed interface AiResult {
    data class Success(val text: String) : AiResult
    data class Failure(val reason: AiFailure) : AiResult
}

object GeminiProtocol {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    val supportedModels = listOf("gemini-3.5-flash-lite", "gemini-3.6-flash")
    const val MAX_CONTEXT_TURNS = 10
    const val MAX_CONTEXT_CHARS = 6_000
    const val MAX_TURN_CHARS = 1_200
    const val MAX_OUTPUT_TOKENS = 512
    const val SYNTHETIC_TEST_NAME = "CIZI test"
    const val SYNTHETIC_TEST_PROMPT = "Reply with exactly: CIZI connection test passed."

    fun shouldRetry(httpStatus: Int, attempt: Int): Boolean = httpStatus in 500..599 && attempt == 0
    fun retryDelaySeconds(header: String?): Long = header?.toLongOrNull()?.coerceIn(0L, 1L) ?: 0L

    fun safeModel(model: String): String = model.takeIf { it in supportedModels } ?: DEFAULT_MODEL

    fun bounded(turns: List<ChatTurn>): List<ChatTurn> {
        var remaining = MAX_CONTEXT_CHARS
        val clean = turns.asSequence()
            .filter { it.role == "user" || it.role == "model" }
            .filter { it.text.isNotBlank() }
            .toList().takeLast(MAX_CONTEXT_TURNS).asReversed().asSequence()
            .mapNotNull { turn ->
                if (remaining <= 0) return@mapNotNull null
                val text = turn.text.take(minOf(MAX_TURN_CHARS, remaining))
                remaining -= text.length
                ChatTurn(turn.role, text).takeIf { text.isNotBlank() }
            }.toList().asReversed()
        return clean
    }

    fun requestJson(turns: List<ChatTurn>, displayName: String): String {
        val safeName = displayName.trim().take(32).ifBlank { "SampleUser" }
        val content = bounded(turns).joinToString(",") { turn ->
            "{\"role\":${Json.quote(turn.role)},\"parts\":[{\"text\":${Json.quote(turn.text)}}]}"
        }
        require(content.isNotEmpty()) { "At least one non-empty conversation turn is required" }
        val system = "You are CIZI, a warm, intelligent and respectful personal AI companion. " +
            "The user’s display name is ${safeName}. Use it sparingly when natural. Be warm, concise, and honest about uncertainty, " +
            "and match the user’s register and script: natural spoken Tamil in Tamil script, or conversational romanized Tanglish when they use it. Never claim to have " +
            "performed an action unless the app has actually confirmed it. This app has not connected " +
            "email, memory, planner, alarms, location or other personal data; do not imply that it has."
        return "{\"systemInstruction\":{\"parts\":[{\"text\":${Json.quote(system)}}]}," +
            "\"contents\":[$content],\"generationConfig\":{\"temperature\":0.65,\"maxOutputTokens\":$MAX_OUTPUT_TOKENS}}"
    }

    fun response(status: Int, body: String): AiResult {
        if (status == 401) return AiResult.Failure(AiFailure.INVALID_KEY)
        if (status == 403) return AiResult.Failure(AiFailure.PERMISSION)
        if (status == 429) return AiResult.Failure(AiFailure.RATE_LIMITED)
        if (status == 408 || status == 504) return AiResult.Failure(AiFailure.TIMEOUT)
        if (status >= 500) return AiResult.Failure(AiFailure.SERVER)
        if (status !in 200..299) return AiResult.Failure(AiFailure.UNKNOWN)
        return try {
            val root = Json.parse(body) as? Map<*, *> ?: return AiResult.Failure(AiFailure.MALFORMED_RESPONSE)
            val feedback = root["promptFeedback"] as? Map<*, *>
            if (feedback?.get("blockReason") != null) return AiResult.Failure(AiFailure.SAFETY_BLOCKED)
            val candidates = root["candidates"] as? List<*> ?: return AiResult.Failure(AiFailure.EMPTY_RESPONSE)
            val candidate = candidates.firstOrNull() as? Map<*, *> ?: return AiResult.Failure(AiFailure.EMPTY_RESPONSE)
            val finish = candidate["finishReason"]?.toString().orEmpty()
            if (finish in setOf("SAFETY", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII")) {
                return AiResult.Failure(AiFailure.SAFETY_BLOCKED)
            }
            val parts = (candidate["content"] as? Map<*, *>)?.get("parts") as? List<*>
            val text = parts.orEmpty().mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
                .joinToString("\n").trim()
            if (text.isEmpty()) AiResult.Failure(AiFailure.EMPTY_RESPONSE) else AiResult.Success(text.take(8_000))
        } catch (_: RuntimeException) {
            AiResult.Failure(AiFailure.MALFORMED_RESPONSE)
        }
    }

    fun userMessage(failure: AiFailure): String = when (failure) {
        AiFailure.OFFLINE -> "CIZI is offline right now. Check your connection and try again."
        AiFailure.MISSING_KEY -> "Connect a Gemini API key in Settings to start an AI conversation."
        AiFailure.CREDENTIAL_STORAGE -> "CIZI could not unlock the encrypted Gemini key. Delete and enter it again in AI Connection settings."
        AiFailure.INVALID_KEY -> "Gemini did not accept this key. Check it in AI Connection settings."
        AiFailure.RATE_LIMITED -> "Gemini's current request limit was reached. Please wait and try again."
        AiFailure.TIMEOUT -> "Gemini took too long to respond. Please try again."
        AiFailure.SERVER -> "Gemini is temporarily unavailable. Please try again shortly."
        AiFailure.PERMISSION -> "This key or project cannot access the selected model. Check AI Studio access and model selection."
        AiFailure.SAFETY_BLOCKED -> "Gemini could not provide a response to that request. Please rephrase it."
        AiFailure.EMPTY_RESPONSE -> "Gemini returned no text this time. Please try again."
        AiFailure.MALFORMED_RESPONSE -> "Gemini returned an unreadable response. Please try again."
        AiFailure.CANCELLED -> "Request cancelled. You can try again whenever you are ready."
        AiFailure.NETWORK -> "CIZI could not reach Gemini. Check your internet connection and try again."
        AiFailure.UNKNOWN -> "The Gemini request could not be completed. Please check the connection settings."
    }
}
