package com.cizi.assistant

import com.cizi.assistant.domain.Session
import com.cizi.assistant.memory.MemoryIntent
import com.cizi.assistant.voice.MicAccess
import com.cizi.assistant.voice.RecognitionLanguage
import com.cizi.assistant.voice.RecognitionRoute
import com.cizi.assistant.voice.VoicePolicy
import com.cizi.assistant.voice.VoiceSession
import org.junit.Assert.*
import org.junit.Test

class VoiceTest {
    @Test fun systemRecognitionRequiresOnlineModeAndSeparateConsent() {
        for (online in listOf(false,true)) for (consent in listOf(false,true)) {
            assertEquals(if (online && consent) RecognitionRoute.SYSTEM else RecognitionRoute.BLOCKED,
                VoicePolicy.recognition(false,true,online,consent))
        }
        assertEquals(RecognitionRoute.UNAVAILABLE,VoicePolicy.recognition(false,false,true,true))
        assertEquals(RecognitionRoute.ON_DEVICE,VoicePolicy.recognition(true,true,false,false))
    }

    @Test fun permissionIsRequestedOnlyForAnEligibleRecognitionPath() {
        assertEquals(MicAccess.BLOCKED,VoicePolicy.micAccess(RecognitionRoute.BLOCKED,false))
        assertEquals(MicAccess.BLOCKED,VoicePolicy.micAccess(RecognitionRoute.UNAVAILABLE,true))
        assertEquals(MicAccess.REQUEST_PERMISSION,VoicePolicy.micAccess(RecognitionRoute.ON_DEVICE,false))
        assertEquals(MicAccess.READY,VoicePolicy.micAccess(RecognitionRoute.SYSTEM,true))
    }

    @Test fun speechOutputRequiresInitializationAndAnInstalledOfflineVoice() {
        assertFalse(VoicePolicy.offlineOutput(false,false,false))
        assertFalse(VoicePolicy.offlineOutput(true,true,false))
        assertFalse(VoicePolicy.offlineOutput(true,false,true))
        assertTrue(VoicePolicy.offlineOutput(true,false,false))
    }

    @Test fun lateRecognitionCannotReplaceDraftAfterCancellation() {
        val voice = VoiceSession()
        val id = voice.start(VoiceSession.Work.RECOGNITION)
        assertTrue(voice.accepts(id,VoiceSession.Work.RECOGNITION))
        voice.end()
        assertFalse(voice.accepts(id,VoiceSession.Work.RECOGNITION))
        val next = voice.start(VoiceSession.Work.RECOGNITION)
        assertFalse(voice.accepts(id,VoiceSession.Work.RECOGNITION))
        assertTrue(voice.accepts(next,VoiceSession.Work.RECOGNITION))
    }

    @Test fun focusLossOrInterruptionInvalidatesPlaybackCallbacks() {
        val voice = VoiceSession()
        val playback = voice.start(VoiceSession.Work.PLAYBACK)
        assertThrows(IllegalArgumentException::class.java) { voice.start(VoiceSession.Work.RECOGNITION) }
        voice.end()
        val recording = voice.start(VoiceSession.Work.RECOGNITION)
        assertFalse(voice.accepts(playback,VoiceSession.Work.PLAYBACK))
        assertTrue(voice.accepts(recording,VoiceSession.Work.RECOGNITION))
    }

    @Test fun transcriptIsDraftUntilExplicitSendAndMemoryStaysLocal() {
        val session = Session()
        session.draft = VoicePolicy.transcript("  Remember that my goal is study. ",1200)
        assertTrue(session.messages.isEmpty())
        assertTrue(session.draft.startsWith("Remember"))
        assertNotNull(MemoryIntent.parse(session.draft))
        val draft = session.draft
        assertTrue(session.submit(draft, localMemory=true))
        assertFalse(session.submit(draft, localMemory=true))
        session.finish("Local memory response")
        assertTrue(session.geminiMessages().isEmpty())
        assertFalse(session.dispatchOnline(true) { error("Unexpected network dispatch") })
    }

    @Test fun localeSelectionsAndBestEffortTanglishUseDocumentedTags() {
        assertEquals("en-IN",RecognitionLanguage.INDIAN_ENGLISH.tag)
        assertEquals("ta-IN",RecognitionLanguage.TAMIL.tag)
        assertEquals("en-IN",RecognitionLanguage.TANGLISH.tag)
    }

    @Test fun pronunciationOnlyChangesWholeNameInSpeechAndAllowsLiteralReplacement() {
        val original = "Hi SampleUser! SyntheticPerson, நண்பரே, and SampleUser."
        assertEquals("Hi நண்பரே! SyntheticPerson, நண்பரே, and நண்பரே.",
            VoicePolicy.pronunciation(original,"SampleUser","நண்பரே"))
        assertEquals(original,VoicePolicy.pronunciation(original,"SampleUser",""))
        assertEquals("Hi $1!",VoicePolicy.pronunciation("Hi SampleUser!","SampleUser","$1"))
    }

    @Test fun emptyAndTruncatedTranscriptsAreSafeForReview() {
        assertEquals("",VoicePolicy.transcript(null,1200))
        assertEquals("",VoicePolicy.transcript("   ",1200))
        assertEquals("a",VoicePolicy.transcript("a😀",2))
    }

    @Test fun languagePreferencesNeverRouteTamilThroughEnglishVoice() {
        val voices = listOf(
            VoicePolicy.OutputVoice("en-US-language","en","US"),
            VoicePolicy.OutputVoice("ta-IN-language","ta","IN")
        )
        assertEquals("en-US-language",VoicePolicy.selectOutputVoice("en","en-US-language","",voices)?.name)
        assertEquals("ta-IN-language",VoicePolicy.selectOutputVoice("ta","ta-IN-language","",voices)?.name)
        assertEquals("ta-IN-language",VoicePolicy.selectOutputVoice("ta","missing","en-US-language",voices)?.name)
        assertNull(VoicePolicy.selectOutputVoice("ta","ta-IN-language","",voices.take(1)))
    }

    @Test fun missingPreferredVoiceUsesOnlyInstalledOfflineLocaleFallback() {
        val voices = listOf(
            VoicePolicy.OutputVoice("en-US-language","en","US"),
            VoicePolicy.OutputVoice("en-IN-language","en","IN")
        )
        assertEquals("en-IN-language",VoicePolicy.selectOutputVoice("en","missing","",voices)?.name)
        assertEquals("en-US-language",VoicePolicy.selectOutputVoice("en","","en-US-language",voices)?.name)
    }

    @Test fun brandPronunciationChangesOnlySpokenWholeWord() {
        assertEquals("Hi See-Zee. CIZILab is here.",
            VoicePolicy.brandPronunciation("Hi CIZI. CIZILab is here.","en"))
        assertEquals("வணக்கம் சிஸி.",VoicePolicy.brandPronunciation("வணக்கம் CIZI.","ta"))
    }

    @Test fun latinTanglishUsesEnglishVoiceAndTamilScriptUsesTamilVoice() {
        assertEquals("en",VoicePolicy.outputLanguage("Nalla irukiya CIZI?"))
        assertEquals("ta",VoicePolicy.outputLanguage("வணக்கம் CIZI"))
    }
}
