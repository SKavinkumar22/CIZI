package com.cizi.assistant.gmail

import android.Manifest
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.cizi.assistant.R
import com.cizi.assistant.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Optional low-priority local-time summaries. Normal delivery fetches authorized Gmail data; no mock appears in UI. */
object GmailBriefingScheduler {
    const val ACTION = "com.cizi.assistant.GMAIL_BRIEFING"
    const val PREFS = "gmail_real_briefings_v1"
    const val ENABLED = "enabled"
    val hours = listOf(7, 14, 21)

    fun nextAt(hour: Int, now: LocalDateTime): LocalDateTime {
        require(hour in hours)
        val today = now.toLocalDate().atTime(hour, 0)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        if (enabled && !GmailAccountStore(context).isVerified()) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        hours.forEach { hour -> pending(context, hour, PendingIntent.FLAG_NO_CREATE)?.let { manager.cancel(it); it.cancel() } }
        prefs.edit().putBoolean(ENABLED, enabled).apply()
        if (enabled) {
            val now = LocalDateTime.now()
            hours.forEach { hour ->
                val at = nextAt(hour, now).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                pending(context, hour, PendingIntent.FLAG_UPDATE_CURRENT)?.let {
                    // Briefings may be delayed by Doze; they are informational, not exact alarms.
                    manager.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, it)
                }
            }
        }
        return true
    }

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(ENABLED, false)) setEnabled(context, GmailAccountStore(context).isVerified())
    }

    private fun pending(context: Context, hour: Int, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, hour, Intent(context, GmailBriefingReceiver::class.java).apply {
            action = ACTION
            data = android.net.Uri.parse("cizi://gmail-briefing/$hour")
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
        if (testId > 0L) { deliverIsolatedTest(context, prefs, hour, testId); return }
        if (!prefs.getBoolean(GmailBriefingScheduler.ENABLED, false) || !GmailAccountStore(context).isVerified()) return
        val pending = goAsync()
        GmailAuthorization.request(context) { authorization ->
            authorization.fold(
                onSuccess = { outcome -> when (outcome) {
                    is AuthorizationOutcome.Token -> Thread({
                        try {
                            val inbox = GmailApiClient().fetchUnread(outcome.value, 20)
                            val summary = GmailPolicy.summarize(inbox.messages)
                            val day = LocalDate.now().toString()
                            val key = "delivered_${day}_$hour"
                            synchronized(GmailBriefingReceiver::class.java) {
                                if (BriefingDeliveryPolicy.shouldDeliver(true, if (prefs.getBoolean(key, false)) day else null, day) && post(
                                        context, 7300 + hour, "CIZI email briefing",
                                        "${summary.unreadCount} unread emails scanned; ${summary.important} need attention.", false)) {
                                    prefs.edit().putBoolean(key, true).commit()
                                }
                            }
                        } catch (_: Exception) {
                            // No email contents or tokens are logged. The next scheduled run can retry.
                        } finally { pending.finish() }
                    }, "cizi-gmail-briefing").start()
                    is AuthorizationOutcome.NeedsUserAction -> {
                        post(context, 7400 + hour, "CIZI Gmail needs attention", "Open CIZI to reconnect read-only Gmail access.", true)
                        pending.finish()
                    }
                } },
                onFailure = { pending.finish() }
            )
        }
    }

    private fun deliverIsolatedTest(context: Context, prefs: android.content.SharedPreferences, hour: Int, testId: Long) {
        val enabledKey = "test_enabled_$testId"
        if (!prefs.getBoolean(enabledKey, false)) return
        val key = "delivered_test_$testId"
        synchronized(GmailBriefingReceiver::class.java) {
            if (!BriefingDeliveryPolicy.shouldDeliver(true, if (prefs.getBoolean(key, false)) "test" else null, "test")) return
            val id = 9000 + (testId % 10000).toInt()
            if (post(context, id, "CIZI test briefing", "Synthetic notification test only.", true)) prefs.edit().putBoolean(key, true).commit()
        }
    }

    private fun post(context: Context, id: Int, title: String, text: String, test: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channelId = if (test) "cizi_gmail_test_v1" else "cizi_gmail_briefing_v2"
        manager.createNotificationChannel(NotificationChannel(channelId,
            if (test) "CIZI Gmail test" else "CIZI email briefings", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id, Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_EMAIL).build())
        return true
    }
}
