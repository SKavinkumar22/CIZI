package com.cizi.assistant

import com.cizi.assistant.domain.PlanCommand
import com.cizi.assistant.domain.PlanCommandParser
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanCommandParserTest {
    private val today = LocalDate.of(2026, 12, 30)

    @Test fun acceptsNaturalAddATaskWording() {
        assertEquals(
            PlanCommand.AddTask("study Python", today.plusDays(1), 9 * 60),
            PlanCommandParser.parse("Add a task to study Python tomorrow at 9 AM", today)
        )
    }

    @Test fun acceptsCreateTaskWithMinutesAndNoonBoundary() {
        assertEquals(
            PlanCommand.AddTask("revise notes", today, 12 * 60 + 30),
            PlanCommandParser.parse("Create a task to revise notes today at 12:30 PM", today)
        )
    }

    @Test fun explicitIsoDateAndMidnightTimeParseTogether() {
        assertEquals(
            PlanCommand.AddTask("UAT probe future", today.plusDays(1), 0),
            PlanCommandParser.parse("Add a task to UAT probe future on 2026-12-31 at 12:00 AM", today)
        )
    }

    @Test fun taskNumbersAreNotMistakenForScheduledTime() {
        assertEquals(
            PlanCommand.AddTask("study unit 2", today, 9 * 60),
            PlanCommandParser.parse("Add task study unit 2 today at 9am", today)
        )
    }

    @Test fun unsupportedTimeRangeRequestsClarification() {
        assertEquals(
            PlanCommand.Clarify,
            PlanCommandParser.parse("Add a task to study Python tomorrow from 9 AM to 10 AM", today)
        )
    }

    @Test fun deleteWithoutDateLeavesDateUnspecifiedForUniqueLookupAcrossDays() {
        assertEquals(
            PlanCommand.DeleteTask("study Python", null),
            PlanCommandParser.parse("delete task study Python", today)
        )
    }

    @Test fun deleteCanTargetAnExplicitFutureDate() {
        assertEquals(
            PlanCommand.DeleteTask("study Python", today.plusDays(1)),
            PlanCommandParser.parse("delete task study Python tomorrow", today)
        )
    }

    @Test fun invalidIsoDatesAreNotSilentlyChangedToToday() {
        assertEquals(
            PlanCommand.Clarify,
            PlanCommandParser.parse("Add a task to study Python on 2026-99-99 at 9 AM", today)
        )
        assertEquals(
            PlanCommand.Clarify,
            PlanCommandParser.parse("delete task study Python 2026-99-99", today)
        )
        assertEquals(
            PlanCommand.Clarify,
            PlanCommandParser.parse("complete task study Python 2026-99-99", today)
        )
    }

    @Test fun missingTimeRequestsClarificationWithoutInventingOne() {
        assertEquals(
            PlanCommand.Clarify,
            PlanCommandParser.parse("Add a task to study Python tomorrow", today)
        )
    }
}
