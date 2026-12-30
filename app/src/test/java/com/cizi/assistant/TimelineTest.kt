package com.cizi.assistant

import com.cizi.assistant.domain.*
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDateTime

class TimelineTest {
    @Test fun dateAndCompletionBoundaries(){
        val now=LocalDateTime.of(2026,12,31,10,30,59)
        val today=now.toLocalDate()
        val task=Task("Sample",630,Rank.HIGH)
        assertTrue(task.overdueAt(today.minusDays(1),now))
        assertFalse(task.overdueAt(today.plusDays(1),now))
        assertFalse(task.overdueAt(today,now))
        assertTrue(task.overdueAt(today,now.plusSeconds(1)))
        task.done=true
        assertFalse(task.overdueAt(today.minusDays(1),now))
    }
}