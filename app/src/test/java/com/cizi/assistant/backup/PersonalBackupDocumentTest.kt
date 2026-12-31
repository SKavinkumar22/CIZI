package com.cizi.assistant.backup

import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import com.cizi.assistant.memory.Category
import com.cizi.assistant.memory.Memory
import com.cizi.assistant.planner.PlanSnapshot
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PersonalBackupDocumentTest {
    private fun sample() = PersonalBackupData(
        listOf(Memory(7, Category.PREFERENCE, "synthetic preference", "tea", 100, 120, "user")),
        PlanSnapshot(listOf(Task("synthetic task", 480, Rank.NORMAL, true, 9, LocalDate.of(2026,12,31), 0, 10)), setOf(9L to LocalDate.of(2026,12,31)), listOf(Alarm(540, "synthetic alarm", true, 11, 0))),
        BackupSettings("Synthetic", true, false, mapOf("theme" to 0, "language" to 1), BackupVoice(1, "offline", "en-US-language", "ta-IN-language", 1f, 1f, 1f, "Alex", false))
    )
    @Test fun documentRoundTripsSyntheticPersonalRecords() {
        val encoded = PersonalBackupDocument.encode(sample())
        val restored = PersonalBackupDocument.decode(encoded)
        assertEquals("synthetic preference", restored.memories.single().subject)
        assertEquals("synthetic task", restored.plan.tasks.single().title)
        assertEquals("synthetic alarm", restored.plan.alarms.single().label)
        assertEquals("en-US-language", restored.settings.voice.english)
        assertFalse(encoded.toString(Charsets.UTF_8).contains("oauth"))
        assertFalse(encoded.toString(Charsets.UTF_8).contains("api_key"))
    }
    @Test fun invalidSensitiveOrConflictingRecordsAreRejectedBeforeRestore() {
        val unsafe = sample().copy(memories = listOf(Memory(1, Category.GENERAL, "API key", "synthetic-token-value", 100, 100, "user")))
        assertTrue(runCatching { PersonalBackupDocument.encode(unsafe) }.isFailure)
        val duplicate = sample().copy(memories = listOf(sample().memories.single(), sample().memories.single().copy(id = 8)))
        assertTrue(runCatching { PersonalBackupDocument.encode(duplicate) }.isFailure)
    }
}
