package com.cizi.assistant.gmail

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.cizi.assistant.R
import com.cizi.assistant.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Explicitly opted-in synthetic briefings; this class never accesses Gmail or the network. */
object GmailBriefingScheduler {
    const val ACTION = "com.cizi.assistant.GMAIL_MOCK_BRIEFING"
    const val PREFS = "gmail_mock_briefings"
    const val ENABLED = "enabled"
    val hours = listOf(7, 14, 21)

    fun nextAt(hour: Int, now: LocalDateTime): LocalDateTime {
        require(hour in hours)
        val today = now.toLocalDate().atTime(hour, 0)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        hours.forEach { hour ->
            pending(context, hour, PendingIntent.FLAG_NO_CREATE)?.let { manager.cancel(it); it.cancel() }
        }
        if (!enabled) return
        val now = LocalDateTime.now()
        hours.forEach { hour ->
            val at = nextAt(hour, now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            pending(context, hour, PendingIntent.FLAG_UPDATE_CURRENT)?.let {
                manager.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, it)
            }
        }
    }

    fun restore(context: Context) {
        if (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, false)) setEnabled(context, true)
    }

    private fun pending(context: Context, hour: Int, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, hour, Intent(context, GmailBriefingReceiver::class.java).apply {
            action = ACTION
            data = android.net.Uri.parse("cizi://gmail-mock-briefing/$hour")
            putExtra("hour", hour)
        }, flag or PendingIntent.FLAG_IMMUTABLE
    )
}

class GmailBriefingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != GmailBriefingScheduler.ACTION) return
        val hour = intent.getIntExtra("hour", -1)
        if (hour !in GmailBriefingScheduler.hours) return
        val prefs = context.getSharedPreferences(GmailBriefingScheduler.PREFS, Context.MODE_PRIVATE)
        val testId = intent.getLongExtra("test_id", 0L)
        val testMode = testId > 0L
        val enabledKey = if (testMode) "test_enabled_$testId" else GmailBriefingScheduler.ENABLED
        if (!prefs.getBoolean(enabledKey, false)) return
        val day = LocalDate.now().toString()
        val key = if (testMode) "delivered_test_$testId" else "delivered_${day}_$hour"
        val notificationId = if (testMode) 9000 + (testId % 10000).toInt() else BASE + hour
        synchronized(GmailBriefingReceiver::class.java) {
            val prior = if (prefs.getBoolean(key, false)) if (testMode) "test" else day else null
            val todayKey = if (testMode) "test" else day
            if (!BriefingDeliveryPolicy.shouldDeliver(prefs.getBoolean(enabledKey, false), prior, todayKey)) return
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Sample Gmail briefings", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, hour, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(notificationId, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("CIZI sample email briefing")
                .setContentText("Mock data only. Open Gmail Intelligence to review the sample summary.")
                .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_EMAIL).build())
            prefs.edit().putBoolean(key, true).commit()
        }
    }

    companion object { private const val CHANNEL = "cizi_gmail_mock_briefing_v1"; private const val BASE = 7300 }
}