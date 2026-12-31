package com.cizi.assistant.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import com.cizi.assistant.R
import com.cizi.assistant.planner.PlanRepository

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action != "com.cizi.assistant.ALERT") return
        val kind=intent.getStringExtra("kind") ?: return
        val id=intent.getLongExtra("id",0)
        val due=intent.getLongExtra("due",0)
        if (kind !in setOf("task", "alarm") || id <= 0 || due <= 0) return
        val userUnlocked = if (Build.VERSION.SDK_INT >= 24)
            context.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked != false else true
        if (!userUnlocked) {
            val store = LockedBootScheduleStore(context)
            if (!store.claim(kind, id, due)) return
            // Labels remain in credential-encrypted storage; use a generic lock-screen safe alert.
            notify(context, kind, id, if (kind == "alarm") "A CIZI alarm is due." else "A CIZI activity reminder is due.")
            AlertScheduler.restoreLockedBoot(context)
            return
        }
        val pending=goAsync()
        Thread({
            try {
                val previousSchedules = LockedBootScheduleStore(context).all()
                PlanRepository(context).use { repo ->
                    val snapshot=repo.load()
                    val task=snapshot.tasks.firstOrNull { kind=="task" && it.id==id }
                    val alarm=snapshot.alarms.firstOrNull { kind=="alarm" && it.id==id }
                    val expected=task?.let { AlertScheduler.nextTask(it,due-60_000L,snapshot.completed) }
                        ?: alarm?.let { AlertScheduler.nextAlarm(it,due-60_000L) }
                    if(canNotify(context) && expected==due && repo.claimDelivery(kind,id,due)) {
                        val label=task?.title ?: alarm?.label ?: return@use
                        notify(context,kind,id,label)
                        if(alarm != null && alarm.repeatDays==0) {
                            val disabled=repo.saveAlarm(alarm.copy(enabled=false))
                            AlertScheduler.alarm(context,disabled)
                        } else if(alarm != null) AlertScheduler.alarm(context,alarm)
                        else if(task != null) AlertScheduler.task(context,task,snapshot.completed)
                    }
                }
            } catch (error: Exception) { android.util.Log.e("CiziAlertDelivery", "Delivery failed (${error.javaClass.simpleName})") }
            finally { pending.finish() }
        },"cizi-alert").start()
    }

    private fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notify(context: Context, kind: String, id: Long, label: String) {
        if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val manager=context.getSystemService(NotificationManager::class.java) ?: return
        val channelId=if(kind=="alarm") "cizi_alarm_v1" else "cizi_reminder_v1"
        val channel=NotificationChannel(channelId,if(kind=="alarm") "CIZI alarms" else "CIZI reminders",
            if(kind=="alarm") NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
        if(kind=="alarm") channel.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        manager.createNotificationChannel(channel)
        val open=PendingIntent.getActivity(context,0,
            Intent(context,com.cizi.assistant.ui.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(context,channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if(kind=="alarm") "CIZI alarm" else "CIZI reminder")
            .setContentText(label).setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(if(kind=="alarm") Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .build()
        manager.notify("$kind:$id".hashCode(),notification)
    }
}

class AlertRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            AlertScheduler.restoreLockedBoot(context)
            return
        }
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")) return
        val pending = goAsync()
        Thread({
            try {
                val previousSchedules = LockedBootScheduleStore(context).all()
                PlanRepository(context).use { repo ->
                    var plan = repo.load()
                    val delivered = LockedBootScheduleStore(context).consumeDelivered()
                    delivered.filter { it.kind == "alarm" }.forEach { claim ->
                        val alarm = plan.alarms.firstOrNull { it.id == claim.id }
                        if (alarm != null && alarm.enabled && alarm.repeatDays == 0 && claim.due <= System.currentTimeMillis())
                            repo.saveAlarm(alarm.copy(enabled = false))
                    }
                    plan = repo.load()
                    AlertScheduler.restore(context, plan.tasks, plan.alarms, plan.completed)
                    AlertScheduler.restoreMissedAfterBoot(context, plan.tasks, plan.alarms, plan.completed, previousSchedules)
                    com.cizi.assistant.gmail.GmailBriefingScheduler.restore(context)
                }
            } catch (error: Exception) {
                android.util.Log.e("CiziAlertRestore", "Boot restore failed (${error.javaClass.simpleName})")
            }
            finally { pending.finish() }
        }, "cizi-restore").start()
    }
}