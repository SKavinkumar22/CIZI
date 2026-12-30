package com.cizi.assistant.ai

import com.cizi.assistant.domain.Session
import com.cizi.assistant.security.Policy
import org.junit.Assert.*
import org.junit.Test

class GeminiProtocolTest {
    @Test fun requestUsesEscapedJsonAndCentralizedPersona() {
        val payload = GeminiProtocol.requestJson(listOf(ChatTurn("user", "Hello \"CIZI\"\\!")), "SampleUser")
        val parsed = Json.parse(payload) as Map<*, *>
        val system = ((parsed["systemInstruction"] as Map<*, *>)["parts"] as List<*>)
            .first() as Map<*, *>
        assertTrue(system["text"].toString().contains("SampleUser"))
        val contents = parsed["contents"] as List<*>
        val turn = contents.single() as Map<*, *>
        assertEquals("Hello \"CIZI\"\\!", (((turn["parts"] as List<*>).single() as Map<*, *>) ["text"]))
        assertEquals(GeminiProtocol.MAX_OUTPUT_TOKENS.toDouble(), (parsed["generationConfig"] as Map<*, *>)["maxOutputTokens"])
    }

    @Test fun contextIsBoundedAndKeepsTheNewestTurns() {
        val input = (0..15).map { ChatTurn(if(it % 2 == 0) "user" else "model", "turn-$it " + "x".repeat(1_500)) }
        val bounded = GeminiProtocol.bounded(input)
        assertTrue(bounded.size <= GeminiProtocol.MAX_CONTEXT_TURNS)
        assertTrue(bounded.sumOf { it.text.length } <= GeminiProtocol.MAX_CONTEXT_CHARS)
        assertTrue(bounded.last().text.startsWith("turn-15"))
        assertTrue(bounded.all { it.text.length <= GeminiProtocol.MAX_TURN_CHARS })
    }

    @Test fun invalidRolesAndBlankTurnsAreExcluded() {
        val result = GeminiProtocol.bounded(listOf(ChatTurn("tool", "secret"), ChatTurn("user", " "), ChatTurn("model", "answer")))
        assertEquals(listOf(ChatTurn("model", "answer")), result)
    }

    @Test fun responseTextIsParsedAndBounded() {
        val result = GeminiProtocol.response(200, """{"candidates":[{"content":{"parts":[{"text":"Hello SampleUser"}]},"finishReason":"STOP"}]}""")
        assertEquals(AiResult.Success("Hello SampleUser"), result)
    }

    @Test fun safetyBlockIsNotPresentedAsAnAnswer() {
        assertEquals(AiResult.Failure(AiFailure.SAFETY_BLOCKED), GeminiProtocol.response(200,
            """{"candidates":[{"content":{"parts":[]},"finishReason":"SAFETY"}]}"""))
        assertEquals(AiResult.Failure(AiFailure.SAFETY_BLOCKED), GeminiProtocol.response(200,
            """{"promptFeedback":{"blockReason":"SAFETY"},"candidates":[]}"""))
    }

    @Test fun emptyAndMalformedResponsesAreDistinct() {
        assertEquals(AiResult.Failure(AiFailure.EMPTY_RESPONSE), GeminiProtocol.response(200, "{" + "\"candidates\":[]}"))
        assertEquals(AiResult.Failure(AiFailure.MALFORMED_RESPONSE), GeminiProtocol.response(200, "not json"))
        assertEquals(AiResult.Failure(AiFailure.EMPTY_RESPONSE), GeminiProtocol.response(200,
            """{"candidates":[{"content":{"parts":[{"text":"  "}]}}]}"""))
    }

    @Test fun httpFailuresAreMappedWithoutEchoingProviderBodiesOrSecrets() {
        val secret = "do-not-log-this-key"
        assertEquals(AiResult.Failure(AiFailure.INVALID_KEY), GeminiProtocol.response(401, secret))
        assertEquals(AiResult.Failure(AiFailure.PERMISSION), GeminiProtocol.response(403, secret))
        assertEquals(AiResult.Failure(AiFailure.RATE_LIMITED), GeminiProtocol.response(429, secret))
        assertEquals(AiResult.Failure(AiFailure.TIMEOUT), GeminiProtocol.response(504, secret))
        val safe = GeminiProtocol.userMessage((GeminiProtocol.response(401, secret) as AiResult.Failure).reason)
        assertFalse(safe.contains(secret))
    }

    @Test fun serverRetryIsBoundedToOneAndDelayIsCapped() {
        assertTrue(GeminiProtocol.shouldRetry(503, 0))
        assertFalse(GeminiProtocol.shouldRetry(503, 1))
        assertFalse(GeminiProtocol.shouldRetry(429, 0))
        assertEquals(1L, GeminiProtocol.retryDelaySeconds("10"))
        assertEquals(0L, GeminiProtocol.retryDelaySeconds("not-a-number"))
    }

    @Test fun onlyDocumentedModelsAreAccepted() {
        assertEquals(GeminiProtocol.DEFAULT_MODEL, GeminiProtocol.safeModel("retired-model"))
        assertEquals("gemini-3.6-flash", GeminiProtocol.safeModel("gemini-3.6-flash"))
    }

    @Test fun syntheticConnectionCheckDoesNotUseProfileOrConversationContext() {
        val payload=GeminiProtocol.requestJson(
            listOf(ChatTurn("user",GeminiProtocol.SYNTHETIC_TEST_PROMPT)),GeminiProtocol.SYNTHETIC_TEST_NAME)
        assertTrue(payload.contains(GeminiProtocol.SYNTHETIC_TEST_PROMPT))
        assertTrue(payload.contains(GeminiProtocol.SYNTHETIC_TEST_NAME))
        assertFalse(payload.contains("SampleUser"))
    }

    @Test fun onlyForegroundGeminiNetworkingIsPermitted() {
        assertTrue(Policy.foregroundGeminiAllowed)
        assertFalse(Policy.networkAllowed)
        assertFalse(Policy.microphoneAllowed)
    }

    @Test fun duplicateSubmissionIsRejectedAndRetryCanReuseLatestPrompt() {
        val session = Session()
        assertTrue(session.submit("Hello"))
        assertFalse(session.submit("again"))
        session.finish(null)
        assertFalse(session.waiting)
        assertTrue(session.error)
        assertEquals("Hello", session.messages.last().text)
        assertTrue(session.messages.last().mine)
        session.waiting = true
        session.finish("Hi SampleUser")
        assertFalse(session.error)
        assertEquals("Hi SampleUser", session.messages.last().text)
        assertFalse(session.messages.last().mine)
    }

    @Test fun offlineAndCancellationMessagesAreHonestAndSanitized() {
        val offline=GeminiProtocol.userMessage(AiFailure.OFFLINE)
        val cancelled=GeminiProtocol.userMessage(AiFailure.CANCELLED)
        assertTrue(offline.contains("connection"))
        assertTrue(cancelled.contains("cancelled"))
        assertFalse(offline.contains("key="))
    }

    @Test fun jsonEscapesControlCharactersAndRejectsTrailingData() {
        val text = "a\nb\t\u0001"
        assertEquals(text, (Json.parse(Json.quote(text)) as String))
        try { Json.parse("{} x"); fail("trailing content should be rejected") }
        catch (_: IllegalArgumentException) { }
    }
}
