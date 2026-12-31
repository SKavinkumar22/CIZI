package com.cizi.assistant

import com.cizi.assistant.alerts.AlertScheduler
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Session
import com.cizi.assistant.domain.Task
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class Phase10ScheduleTest {
    private fun instant(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(LocalTime.of(hour,minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun recurringTaskFollowsWeekdayMaskAndCompletion() {
        val monday=LocalDate.of(2026,12,28)
        val task=Task("Synthetic",600,Rank.NORMAL,id=42,startDate=monday,repeatDays=31,remindBefore=10)
        assertEquals(instant(monday,9,50),AlertScheduler.nextTask(task,instant(monday,8)))
        assertEquals(instant(monday.plusDays(1),9,50),AlertScheduler.nextTask(task,instant(monday,8),setOf(42L to monday)))
        assertEquals(instant(monday.plusDays(7),9,50),AlertScheduler.nextTask(task,instant(monday.plusDays(4),11)))
    }

    @Test fun completedOneTimeTaskHasNoReminder() {
        val date=LocalDate.of(2026,12,29)
        val task=Task("Synthetic",600,Rank.HIGH,true,5,date,0,30)
        assertNull(AlertScheduler.nextTask(task,instant(date,8)))
        assertEquals(instant(date,9,30),AlertScheduler.nextTask(task.copy(done=false),instant(date,8)))
    }

    @Test fun midnightActivityReminderCanOccurPreviousEvening() {
        val date=LocalDate.of(2026,12,30)
        val task=Task("Synthetic",30,Rank.NORMAL,id=8,startDate=date,repeatDays=127,remindBefore=60)
        assertEquals(instant(date.minusDays(1),23,30),
            AlertScheduler.nextTask(task,instant(date.minusDays(1),22)))
    }

    @Test fun disabledAlarmDoesNotScheduleAndRecurringAlarmSkipsDays() {
        val monday=LocalDate.of(2026,12,28)
        val alarm=Alarm(420,"Synthetic",true,9,31)
        assertNull(AlertScheduler.nextAlarm(alarm.copy(enabled=false),instant(monday,6)))
        assertEquals(instant(monday.plusDays(7),7),AlertScheduler.nextAlarm(alarm,instant(monday.plusDays(4),8)))
    }

    @Test fun missedOneShotAlarmDoesNotRollOverToTheNextDay() {
        val monday = LocalDate.of(2026,12,28)
        val oneShot = Alarm(420, "Synthetic", true, 10, 0)
        assertEquals(instant(monday,7), AlertScheduler.nextAlarm(oneShot, instant(monday,6)))
        assertNull(AlertScheduler.nextAlarm(oneShot, instant(monday,8)))
    }
    @Test fun rebootRecoverySelectsOnlyTheLatestRecentMissedOccurrence() {
        val now = instant(LocalDate.of(2026,12,31),12)
        val dueTimes = listOf(now - 50 * 60_000L, now - 4 * 60_000L, now + 60_000L)
        assertEquals(now - 4 * 60_000L,
            com.cizi.assistant.alerts.MissedAlertRecovery.latestRecent(dueTimes, now))
        assertNull(com.cizi.assistant.alerts.MissedAlertRecovery.latestRecent(listOf(now - 31 * 60_000L), now))
        assertNull(com.cizi.assistant.alerts.MissedAlertRecovery.latestRecent(listOf(now + 1_000L), now))
    }
    @Test fun installedPlanSurvivesDayNavigationAndOccurrenceCompletion() {
        val monday=LocalDate.of(2026,12,28)
        val task=Task("Synthetic",600,Rank.NORMAL,id=1,startDate=monday,repeatDays=127)
        val session=Session(monday)
        session.installPlan(listOf(task),setOf(1L to monday),emptyList())
        assertTrue(session.schedule().single().done)
        session.day=monday.plusDays(1)
        assertFalse(session.schedule().single().done)
        assertEquals(1,session.allPlannedTasks().size)
    }
}
