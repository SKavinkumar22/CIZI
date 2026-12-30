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

/** Only user-created local alarms and opted-in task reminders are scheduled. */
object AlertScheduler {
    private fun epoch(date: LocalDate, minute: Int): Long = LocalDateTime.of(date,
        LocalTime.of(minute / 60, minute % 60)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun nextTask(task: Task, after: Long = System.currentTimeMillis(),
                 completed: Set<Pair<Long, LocalDate>> = emptySet()): Long? {
        val start = task.startDate ?: return null
        if(task.remindBefore <= 0) return null
        val current = Instant.ofEpochMilli(after).atZone(ZoneId.systemDefault()).toLocalDate()
        if(task.repeatDays == 0) return (epoch(start, task.minute) - task.remindBefore * 60_000L)
            .takeIf { !task.done && it > after }
        for(offset in -1..8) {
            val date=current.plusDays(offset.toLong())
            if(date.isBefore(start) || (task.repeatDays and (1 shl (date.dayOfWeek.value-1))) == 0 ||
                (task.id to date) in completed) continue
            val due=epoch(date,task.minute)-task.remindBefore*60_000L
            if(due>after) return due
        }
        return null
    }
    fun nextAlarm(alarm: Alarm, after: Long = System.currentTimeMillis()): Long? {
        if(!alarm.enabled) return null
        val current=Instant.ofEpochMilli(after).atZone(ZoneId.systemDefault()).toLocalDate()
        for(offset in 0..8) {
            val date=current.plusDays(offset.toLong())
            if(alarm.repeatDays != 0 && (alarm.repeatDays and (1 shl (date.dayOfWeek.value-1))) == 0) continue
            val due=epoch(date,alarm.minute)
            if(due>after) return due
            if(alarm.repeatDays == 0 && offset >= 1) break
        }
        return null
    }
    private fun pending(context: Context, kind: String, id: Long, due: Long,
                        flags: Int): PendingIntent? = PendingIntent.getBroadcast(context,
        "$kind:$id".hashCode(), Intent(context, AlertReceiver::class.java).apply {
            action="com.cizi.assistant.ALERT"
            data=Uri.parse("cizi://alert/$kind/$id")
            putExtra("kind",kind); putExtra("id",id); putExtra("due",due)
        }, flags or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(context: Context, kind: String, id: Long) {
        if(id<=0) return
        pending(context,kind,id,0,PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java)?.cancel(it)
            it.cancel()
        }
    }
    private fun schedule(context: Context, kind: String, id: Long, due: Long?) {
        cancel(context,kind,id)
        if(id<=0 || due==null) return
        val service=context.getSystemService(AlarmManager::class.java) ?: return
        val intent=pending(context,kind,id,due,PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if(Build.VERSION.SDK_INT < 31 || service.canScheduleExactAlarms())
                service.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent)
            else service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent)
        } catch (_: SecurityException) {
            service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,intent)
        }
    }
    fun task(context: Context, item: Task, completed: Set<Pair<Long, LocalDate>> = emptySet()) =
        schedule(context,"task",item.id,nextTask(item,completed=completed))
    fun alarm(context: Context, item: Alarm) = schedule(context,"alarm",item.id,nextAlarm(item))
    fun restore(context: Context, tasks: List<Task>, alarms: List<Alarm>,
                completed: Set<Pair<Long, LocalDate>> = emptySet()) {
        tasks.forEach { task(context,it,completed) }
        alarms.forEach { alarm(context,it) }
    }
}
