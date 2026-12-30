package com.cizi.assistant

import com.cizi.assistant.domain.Session
import com.cizi.assistant.memory.Category
import com.cizi.assistant.memory.MemoryIntent
import com.cizi.assistant.memory.MemoryPolicy
import org.junit.Assert.*
import org.junit.Test

class MemoryTest {
    @Test fun parsesExplicitSaveAndUpdate() {
        assertEquals(MemoryIntent.Save("preferred programming language", "Python", false),
            MemoryIntent.parse("Remember that my preferred programming language is Python."))
        assertEquals(MemoryIntent.Save("programming preference", "Kotlin", true),
            MemoryIntent.parse("Update my programming preference to Kotlin."))
    }

    @Test fun parsesRetrievalAndDeletion() {
        assertEquals(MemoryIntent.ListAll, MemoryIntent.parse("What do you remember about me?"))
        assertEquals(MemoryIntent.Find("preferred programming language"),
            MemoryIntent.parse("What is my preferred programming language?"))
        assertEquals(MemoryIntent.Forget("programming preference"),
            MemoryIntent.parse("Forget my programming preference."))
    }

    @Test fun ambiguousAndOrdinaryChatAreDistinct() {
        assertEquals(MemoryIntent.Clarify, MemoryIntent.parse("Remember it"))
        assertEquals(MemoryIntent.Clarify, MemoryIntent.parse("Please remember this"))
        assertNull(MemoryIntent.parse("Explain Python coroutines"))
    }

    @Test fun unsupportedMemoryDirectivesStayLocal() {
        for (phrase in listOf("Remember this.", "Please save this.", "Please save the synthetic project label Violet.",
            "Keep this in memory.", "Make a note of this.", "Don't forget this.",
            "Store this information.", "Update what you remember.", "Forget this information.",
            "Nyabagam vechuko.", "Idha save panniko.", "Idha marandhudu.",
            "நினைவில் வைத்துக்கொள்.", "இதை மறந்துவிடு.")) {
            assertNotNull(phrase, MemoryIntent.parse(phrase))
        }
        for (question in listOf("What is virtual memory?", "How do I save a file?",
            "What does Nyabagam vechuko mean?", "Why do computers store information?")) {
            assertNull(question, MemoryIntent.parse(question))
        }
    }

    @Test fun rejectsSyntheticTokenShapes() {
        for (value in listOf("Bearer abcdef12345", "ghp_synthetic123", "eyJdemo.header.signature",
            "routing number 1234", "UPI PIN 1234")) {
            assertThrows(IllegalArgumentException::class.java) { MemoryPolicy.validate("note", value) }
        }
    }

    @Test fun aliasesNormalizeToOneSubjectAndCategory() {
        assertEquals(MemoryPolicy.key("Preferred Programming Language"), MemoryPolicy.key("my programming preference"))
        assertEquals("gym time", MemoryPolicy.key("My gym timing"))
        assertEquals(Category.PREFERENCE, MemoryPolicy.category(MemoryPolicy.key("Programming preference")))
    }

    @Test fun validatesTamilAndRejectsSecretsAndAmbiguousKeys() {
        MemoryPolicy.validate("மொழி", "தமிழ்")
        for ((key, value) in listOf("password" to "fake", "note" to "API key: synthetic",
            "note" to "test@example.invalid", "card number" to "1234", "it" to "Python")) {
            assertThrows(IllegalArgumentException::class.java) { MemoryPolicy.validate(key, value) }
        }
    }

    @Test fun localTurnNeverBecomesAnActiveGeminiRequest() {
        val session = Session()
        assertTrue(session.submit("Remember that my goal is study", localMemory=true))
        assertTrue(session.localMemoryPending)
        assertFalse(session.beginRequest())
        session.finish("I saved your goal.")
        assertFalse(session.waiting)
        assertTrue(session.messages.all { it.localMemory })
        assertTrue(session.geminiMessages().isEmpty())
        assertTrue(session.submit("Ordinary chat"))
        assertEquals(listOf("Ordinary chat"), session.geminiMessages().map { it.text })
        session.finish("Gemini reply", fromGemini=true)
        assertEquals(listOf("Ordinary chat", "Gemini reply"), session.geminiMessages().map { it.text })
        assertFalse(session.beginRequest())
    }

    @Test fun localOnlyBlocksMockTransportIncludingWithSavedConsent() {
        val session = Session()
        var calls = 0
        val transport = { calls++; true }
        assertFalse(session.dispatchOnline(true, transport))
        assertFalse(session.selectConversationMode(true))
        assertFalse(session.dispatchOnline(true, transport))
        assertEquals(0, calls)
        assertTrue(session.selectConversationMode(true, informedConsent=true))
        assertFalse(session.dispatchOnline(false, transport))
        assertTrue(session.dispatchOnline(true, transport))
        assertEquals(1, calls)
        session.clearConversation()
        assertFalse(session.dispatchOnline(true, transport))
        assertEquals(1, calls)
    }

    @Test fun switchingModesDropsEarlierMessagesAndDraftWithoutDispatch() {
        val session = Session()
        assertTrue(session.submit("Remember that my goal is study", localMemory=true))
        assertFalse(session.selectConversationMode(true, informedConsent=true))
        session.finish("Synthetic local memory response")
        session.draft = "Synthetic unsent draft"
        assertTrue(session.selectConversationMode(true, informedConsent=true))
        assertTrue(session.geminiMessages().isEmpty())
        assertEquals("", session.draft)
        assertTrue(session.submit("Synthetic online turn"))
        session.finish("Synthetic online response", fromGemini=true)
        assertEquals(2, session.geminiMessages().size)
        assertTrue(session.selectConversationMode(false))
        assertTrue(session.geminiMessages().isEmpty())
        assertFalse(session.dispatchOnline(true) { error("Local Only reached transport") })
    }

    @Test fun demoIsDistinctFromLocalMemoryAndGemini() {
        val session = Session()
        session.previewReply("Synthetic preview")
        assertFalse(session.messages.single().localMemory)
        assertFalse(session.messages.single().fromGemini)
    }
}
