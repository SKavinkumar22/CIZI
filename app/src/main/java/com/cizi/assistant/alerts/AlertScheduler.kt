package com.cizi.assistant.alerts

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** User-created alarms and opt-in reminders. Lock-screen recovery stores numeric scheduling metadata only. */
object AlertScheduler {
    private fun epoch(date: LocalDate, minute: Int): Long = LocalDateTime.of(date,
        LocalTime.of(minute / 60, minute % 60)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun nextTask(task: Task, after: Long = System.currentTimeMillis(),
                 completed: Set<Pair<Long, LocalDate>> = emptySet()): Long? {
        val start = task.startDate ?: return null
        if (task.remindBefore <= 0) return null
        val current = Instant.ofEpochMilli(after).atZone(ZoneId.systemDefault()).toLocalDate()
        if (task.repeatDays == 0) return (epoch(start, task.minute) - task.remindBefore * 60_000L)
            .takeIf { !task.done && it > after }
        for (offset in -1..8) {
            val date = current.plusDays(offset.toLong())
            if (date.isBefore(start) || (task.repeatDays and (1 shl (date.dayOfWeek.value - 1))) == 0 ||
                (task.id to date) in completed) continue
            val due = epoch(date, task.minute) - task.remindBefore * 60_000L
            if (due > after) return due
        }
        return null
    }

    fun nextAlarm(alarm: Alarm, after: Long = System.currentTimeMillis()): Long? {
        if (!alarm.enabled) return null
        val current = Instant.ofEpochMilli(after).atZone(ZoneId.systemDefault()).toLocalDate()
        if (alarm.repeatDays == 0)
            return epoch(current, alarm.minute).takeIf { it > after }
        for (offset in 0..8) {
            val date = current.plusDays(offset.toLong())
            if ((alarm.repeatDays and (1 shl (date.dayOfWeek.value - 1))) == 0) continue
            val due = epoch(date, alarm.minute)
            if (due > after) return due
        }
        return null
    }
    private fun taskOccurrences(task: Task, completed: Set<Pair<Long, LocalDate>>, after: Long): List<Long> {
        val result = mutableListOf<Long>()
        var cursor = after
        repeat(MAX_MIRRORED_OCCURRENCES) {
            val due = nextTask(task, cursor, completed) ?: return result
            result += due
            cursor = due + 1_000L
            if (task.repeatDays == 0) return result
        }
        return result
    }

    private fun alarmOccurrences(alarm: Alarm, after: Long): List<Long> {
        val result = mutableListOf<Long>()
        var cursor = after
        repeat(MAX_MIRRORED_OCCURRENCES) {
            val due = nextAlarm(alarm, cursor) ?: return result
            result += due
            cursor = due + 1_000L
            if (alarm.repeatDays == 0) return result
        }
        return result
    }

    private fun pending(context: Context, kind: String, id: Long, due: Long,
                        flags: Int): PendingIntent? = PendingIntent.getBroadcast(context,
        "$kind:$id".hashCode(), Intent(context, AlertReceiver::class.java).apply {
            action = "com.cizi.assistant.ALERT"
            data = Uri.parse("cizi://alert/$kind/$id")
            putExtra("kind", kind); putExtra("id", id); putExtra("due", due)
        }, flags or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(context: Context, kind: String, id: Long) {
        if (id <= 0) return
        LockedBootScheduleStore(context).remove(kind, id)
        pending(context, kind, id, 0, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java)?.cancel(it)
            it.cancel()
        }
    }

    private fun schedule(context: Context, kind: String, id: Long, due: Long?, mirrored: List<Long>) {
        cancel(context, kind, id)
        if (id <= 0 || due == null) return
        LockedBootScheduleStore(context).replace(kind, id, mirrored)
        val service = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pending(context, kind, id, due, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (Build.VERSION.SDK_INT < 31 || service.canScheduleExactAlarms())
                service.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, intent)
            else service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, intent)
        } catch (_: SecurityException) {
            service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, intent)
        }
    }

    fun task(context: Context, item: Task, completed: Set<Pair<Long, LocalDate>> = emptySet()) {
        val occurrences = taskOccurrences(item, completed, System.currentTimeMillis())
        schedule(context, "task", item.id, occurrences.firstOrNull(), occurrences)
    }

    fun alarm(context: Context, item: Alarm) {
        val occurrences = alarmOccurrences(item, System.currentTimeMillis())
        schedule(context, "alarm", item.id, occurrences.firstOrNull(), occurrences)
    }

    fun restore(context: Context, tasks: List<Task>, alarms: List<Alarm>,
                completed: Set<Pair<Long, LocalDate>> = emptySet()) {
        tasks.forEach { task(context, it, completed) }
        alarms.forEach { alarm(context, it) }
    }

    /** Called only from a direct-boot-aware receiver, before credential-protected app data is available. */
    fun restoreLockedBoot(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        LockedBootScheduleStore(context).all().forEach { schedule ->
            val due = schedule.dueTimes.firstOrNull() ?: return@forEach
            val operation = pending(context, schedule.kind, schedule.id, due, PendingIntent.FLAG_UPDATE_CURRENT) ?: return@forEach
            val whenToFire = due.coerceAtLeast(now + 1_000L)
            try {
                if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenToFire, operation)
                else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenToFire, operation)
            } catch (_: SecurityException) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenToFire, operation)
            }
        }
    }

    /** Re-arms a recent occurrence that fell due while Android was restarting. */
    fun restoreMissedAfterBoot(context: Context, tasks: List<Task>, alarms: List<Alarm>,
                               completed: Set<Pair<Long, LocalDate>>,
                               previous: List<LockedSchedule>, now: Long = System.currentTimeMillis()) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        previous.forEach { schedule ->
            val due = MissedAlertRecovery.latestRecent(schedule.dueTimes, now) ?: return@forEach
            val expected = when (schedule.kind) {
                "task" -> tasks.firstOrNull { it.id == schedule.id }?.let { nextTask(it, due - 60_000L, completed) }
                "alarm" -> alarms.firstOrNull { it.id == schedule.id }?.let { nextAlarm(it, due - 60_000L) }
                else -> null
            }
            if (expected != due) return@forEach
            val operation = pending(context, schedule.kind, schedule.id, due, PendingIntent.FLAG_UPDATE_CURRENT)
                ?: return@forEach
            val trigger = now + 1_000L
            try {
                if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
                else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
            } catch (_: SecurityException) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, operation)
            }
        }
    }

    /** OEM boot receivers can be deferred; retry schedule restoration when the user opens CIZI. */
    fun restoreOnAppLaunch(context: Context) {
        val app = context.applicationContext
        Thread({
            try {
                val previous = LockedBootScheduleStore(app).all()
                com.cizi.assistant.planner.PlanRepository(app).use { repository ->
                    val plan = repository.load()
                    restore(app, plan.tasks, plan.alarms, plan.completed)
                    restoreMissedAfterBoot(app, plan.tasks, plan.alarms, plan.completed, previous)
                }
            } catch (error: Exception) {
                android.util.Log.e("CiziAlertRestore", "App-launch restore failed (${error.javaClass.simpleName})")
            }
        }, "cizi-launch-restore").start()
    }
    private const val MAX_MIRRORED_OCCURRENCES = 32
}
