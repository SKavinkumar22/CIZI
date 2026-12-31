package com.cizi.assistant.memory

import android.app.AlarmManager
import android.app.Instrumentation
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import com.cizi.assistant.R
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Screen
import com.cizi.assistant.gmail.GmailBriefingReceiver
import com.cizi.assistant.gmail.GmailBriefingScheduler
import com.cizi.assistant.planner.PlanRepository
import com.cizi.assistant.ui.MainActivity
import com.cizi.assistant.weather.AndroidWeatherStore
import com.cizi.assistant.weather.WeatherJsonParser
import com.cizi.assistant.weather.WeatherLocation
import java.util.UUID

/** Runs UI-level Conversation and mock-briefing checks with unique disposable records. */
internal fun Instrumentation.runConversationAndBriefingChecks(app: Context): String {
    val weatherStore = AndroidWeatherStore(app)
    val originalWeatherConsent = weatherStore.requestsAllowed()
    val originalWeatherLocation = weatherStore.selectedLocation()
    val originalWeatherSnapshot = weatherStore.snapshot()
    val appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    val originalAppearance = appearance.all.toMap()
    check(appearance.edit().putBoolean("ready", true).commit())
    val activity = startActivitySync(Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    val travelPrefs = app.getSharedPreferences("cizi.travel.offline", Context.MODE_PRIVATE)
    val originalTravelValues = travelPrefs.all.toMap()
    val originalTravelConsent = travelPrefs.getBoolean("travel_external_allowed", false)
    val prefs = app.getSharedPreferences(GmailBriefingScheduler.PREFS, Context.MODE_PRIVATE)
    val scheduleWasEnabled = prefs.getBoolean(GmailBriefingScheduler.ENABLED, false)
    val gmailWasVerified = com.cizi.assistant.gmail.GmailAccountStore(app).isVerified()
    val title = "RC1_probe_" + UUID.randomUUID().toString().take(8)
    var alarmId = 0L
    var reminderId = 0L
    var memorySubject = ""
    var futureTaskTitle = ""
    val apiCountsBefore = intArrayOf(0, 0)
    try {
        val syntheticWeatherLocation = WeatherLocation("Synthetic Weather City", 12.9, 77.6, "Asia/Kolkata")
        val today = java.time.LocalDate.now()
        val dayTimes = (0..6).joinToString(",") { "\"${today.plusDays(it.toLong())}\"" }
        val forecastJson = """{"current":{"time":"${today}T12:00","temperature_2m":37,"relative_humidity_2m":62,"precipitation":1.2,"weather_code":61,"wind_speed_10m":14},"hourly":{"time":["${today}T12:00"],"temperature_2m":[37],"relative_humidity_2m":[62],"precipitation_probability":[88],"weather_code":[61],"wind_speed_10m":[14]},"daily":{"time":[$dayTimes],"temperature_2m_max":[38,38,37,36,36,35,35],"temperature_2m_min":[28,28,27,27,26,26,26],"precipitation_probability_max":[90,88,70,60,50,40,30],"precipitation_sum":[8,7,5,3,2,1,0],"weather_code":[61,61,61,61,61,2,1],"wind_speed_10m_max":[18,18,16,15,14,12,10]}}"""
        weatherStore.setRequestsAllowed(false)
        travelPrefs.edit().putBoolean("travel_external_allowed", false).commit()
        weatherStore.setSelectedLocation(syntheticWeatherLocation)
        weatherStore.setSnapshot(WeatherJsonParser.parseForecast(forecastJson, syntheticWeatherLocation, System.currentTimeMillis() - 4 * 60 * 60 * 1000L))
        runOnMainSync { activity.render(true) }
        runOnMainSync { activity.state.selectConversationMode(false) }
        apiCountsBefore[0] = activity.model.aiConfig.requestCount
        apiCountsBefore[1] = activity.model.aiConfig.successCount
        fun findUi(predicate: (View) -> Boolean): View? {
            var match: View? = null
            runOnMainSync { match = find(activity.window.decorView, predicate) }
            return match
        }
        val screens = listOf(Screen.HOME, Screen.PLANNER, Screen.INSIGHTS, Screen.ALARMS,
            Screen.SETTINGS, Screen.CHAT, Screen.MAIL, Screen.MEMORY, Screen.TRAVEL, Screen.ANALYTICS, Screen.WEATHER)
        for (screen in screens) {
            runOnMainSync { activity.open(screen) }
            waitForIdleSync()
            check(activity.state.screen == screen) { "Screen navigation failed: $screen" }
            if (screen == Screen.HOME || screen == Screen.PLANNER || screen == Screen.INSIGHTS) {
                check(findUi { it is TextView && it.text.toString() == activity.getString(R.string.weather_tip_umbrella) } != null) {
                    "Synthetic weather advice missing from $screen"
                }
            }
            if (screen == Screen.TRAVEL) {
                check(findUi { it is EditText && it.hint.toString() == activity.getString(R.string.travel_search_hint) } != null) {
                    "Real Travel destination field missing"
                }
                check(findUi { it is TextView && it.text.toString().contains("simulated", true) } != null) {
                    "Travel provider limitation was not disclosed"
                }
            }
            if (screen == Screen.WEATHER) {
                check(await(5000) { findUi { it is EditText && it.contentDescription == activity.getString(R.string.weather_city_hint) } != null }) {
                    "Weather screen manual location control missing"
                }
                check(await(5000) { findUi { it is TextView && it.text.toString().contains("Synthetic Weather City") } != null }) {
                    "Synthetic forecast was not rendered"
                }
                check(findUi { it is TextView && it.text.toString() == activity.getString(R.string.weather_stale) } != null) {
                    "Stale forecast marker was not rendered"
                }
                val searchField = findUi { it is EditText && it.contentDescription == activity.getString(R.string.weather_city_hint) } as EditText
                val searchButton = findUi { it is TextView && it.text.toString() == activity.getString(R.string.weather_search) }
                runOnMainSync { searchField.setText("Synthetic search query"); check(searchButton?.performClick() == true) }
                check(!activity.model.weatherBusy() && weatherStore.selectedLocation() == syntheticWeatherLocation) {
                    "Manual search bypassed disabled external-request consent"
                }
            }
        }
        com.cizi.assistant.gmail.GmailAccountStore(app).setVerified(true) // isolated instrumentation marker only
        runOnMainSync { activity.open(Screen.MAIL) }
        check(await(5000) { findUi { it is TextView && it.text.toString() == activity.getString(R.string.gmail_no_data) } != null }) {
            "Gmail screen must show an empty state instead of sample email data"
        }
        GmailBriefingScheduler.setEnabled(app, false)
        val toggle = findUi {
            it is CompoundButton && it.text.toString().contains("Enable real email briefings")
        } as? CompoundButton ?: error("Briefing schedule toggle missing")
        runOnMainSync { toggle.performClick() }
        check(await(3000) { prefs.getBoolean(GmailBriefingScheduler.ENABLED, false) }) { "Briefing schedule enable failed" }
        val existing14 = briefingPending(app, 14, PendingIntent.FLAG_NO_CREATE)
        if (existing14 != null) { app.getSystemService(AlarmManager::class.java)?.cancel(existing14); existing14.cancel() }
        GmailBriefingScheduler.restore(app)
        check(await(8000) { briefingPending(app, 14, PendingIntent.FLAG_NO_CREATE) != null }) { "Boot receiver did not restore enabled briefing schedule" }
        val onToggle = findUi {
            it is CompoundButton && it.text.toString().contains("Enable real email briefings")
        } as CompoundButton
        runOnMainSync { onToggle.performClick() }
        check(await(3000) { !prefs.getBoolean(GmailBriefingScheduler.ENABLED, true) }) { "Briefing schedule disable failed" }
        check(runIsolatedScheduledBriefing(app))

        runOnMainSync { activity.open(Screen.CHAT); activity.state.selectConversationMode(false) }
        check(!activity.state.onlineConversation) { "Local Only was not active" }
        fun send(message: String, expectReply: Boolean = true) {
            check(await(12000) { !activity.state.waiting }) { "Previous Conversation action did not finish" }
            val previousReply = activity.state.messages.lastOrNull { !it.mine }?.text
            runOnMainSync {
                val input = find(activity.window.decorView) {
                    it is EditText && it.contentDescription == activity.getString(R.string.message)
                } as? EditText ?: error("Conversation input not found")
                val button = find(activity.window.decorView) {
                    it is ImageButton && it.contentDescription == activity.getString(R.string.send)
                } as? ImageButton ?: error("Conversation Send button not found")
                input.setText(message)
                check(button.performClick()) { "Send click was rejected" }
            }
            waitForIdleSync()
            if (expectReply) check(await(12000) { !activity.state.waiting && activity.state.messages.lastOrNull { !it.mine }?.text != previousReply }) {
                "Conversation did not finish the synthetic message: ${message.take(50)}"
            }
        }
        fun storedTask(query: String = title) = PlanRepository(app).use { repo -> repo.load().tasks.firstOrNull { it.title == query } }
        fun waitUntil(timeout: Long = 8000, predicate: () -> Boolean): Boolean = await(timeout, predicate)

        send("add task $title today at 11:57pm")
        check(waitUntil { storedTask() != null && activity.state.allPlannedTasks().any { it.title == title } }) {
            "Task creation or Conversation state refresh failed"
        }
        check(activity.state.messages.lastOrNull { !it.mine }?.text?.contains("Added $title") == true) {
            "Task response was not rendered in Conversation"
        }
        send("show my tasks")
        check(waitUntil { activity.state.messages.lastOrNull { !it.mine }?.text?.contains(title) == true }) {
            "Conversation task listing did not include the persisted activity"
        }
        send("complete task $title")
        check(waitUntil { storedTask()?.done == true && activity.state.allPlannedTasks().any { it.title == title && it.done } }) {
            "Task completion did not persist and refresh (dbDone=${storedTask()?.done}, uiDone=${activity.state.allPlannedTasks().firstOrNull { it.title == title }?.done}, reply=${activity.state.messages.lastOrNull { !it.mine }?.text})"
        }
        send("delete task $title")
        check(waitUntil(3000) { activity.model.planConfirmation.hasPending() }) { "Delete did not ask confirmation" }
        val beforeCancel = checkNotNull(storedTask())
        send("please leave that activity alone")
        check(activity.model.planConfirmation.hasPending() && storedTask() == beforeCancel) {
            "Unrelated input authorized or changed a destructive action"
        }
        send("cancel")
        check(waitUntil(3000) { !activity.model.planConfirmation.hasPending() })
        check(storedTask() == beforeCancel && activity.state.allPlannedTasks().any { it.title == title }) {
            "Cancellation changed persisted or visible plan state"
        }
        send("delete task $title")
        check(waitUntil(3000) { activity.model.planConfirmation.hasPending() })
        send("confirm")
        check(waitUntil { storedTask() == null && activity.state.allPlannedTasks().none { it.title == title } }) {
            "Confirmed delete did not execute exactly once or refresh state"
        }
        check(activity.state.messages.lastOrNull { !it.mine }?.text?.contains("Deleted $title") == true)
        check(activity.model.planConfirmation.resolve("confirm") == com.cizi.assistant.domain.DestructiveConfirmation.Resolution.None)

        futureTaskTitle = "$title future"
        val futureDate = java.time.LocalDate.now().plusDays(1)
        val futureMinute = PlanRepository(app).use { repo ->
            val occupied = repo.load().tasks.filter { it.startDate == futureDate }.map { it.minute }.toSet()
            (0 until 1440).first { it !in occupied }
        }
        val futureTime = java.time.LocalTime.of(futureMinute / 60, futureMinute % 60)
            .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US))
        val futureCommand = "Add a task to $futureTaskTitle on $futureDate at $futureTime"
        val parsedFutureCommand = com.cizi.assistant.domain.PlanCommandParser.parse(futureCommand, java.time.LocalDate.now())
        send(futureCommand)
        check(waitUntil { storedTask(futureTaskTitle)?.startDate == futureDate && storedTask(futureTaskTitle)?.minute == futureMinute }) {
            "Natural Conversation task did not persist: parsed=" + parsedFutureCommand +
                ", expected=" + futureDate + "/" + futureMinute +
                ", found=" + PlanRepository(app).use { repo -> repo.load().tasks.filter { it.title.contains(title) } } +
                ", reply=" + activity.state.messages.lastOrNull { !it.mine }?.text
        }
        val beforeInvalidDate = PlanRepository(app).use { it.load().tasks }
        send("Add a task to invalid date probe on 2026-99-99 at 9 AM")
        check(activity.state.messages.lastOrNull { !it.mine }?.text?.contains("clarify",true) == true &&
            PlanRepository(app).use { it.load().tasks } == beforeInvalidDate) {
            "Invalid date was not clarified without changing persisted planner state"
        }
        send("delete task $futureTaskTitle")
        check(waitUntil(3000) { activity.model.planConfirmation.hasPending() }) {
            "Date-less future-task delete did not ask confirmation"
        }
        send("confirm")
        check(waitUntil { storedTask(futureTaskTitle) == null && activity.state.allPlannedTasks().none { it.title == futureTaskTitle } }) {
            "Confirmed date-less delete did not find the future task or refresh state"
        }

        send("set alarm $title at 11:57pm")
        check(await(8000) { PlanRepository(app).use { repo -> repo.load().alarms.any { it.label == title } } && activity.state.alarms.any { it.label == title } }) {
            "Conversation alarm creation did not persist and refresh"
        }
        val alarm = PlanRepository(app).use { repo -> repo.load().alarms.single { it.label == title } }
        alarmId = alarm.id
        check(alertPending(app, "alarm", alarm.id) != null) { "Conversation-created alarm was not scheduled" }
        check(PlanRepository(app).use { it.load().alarms.any { saved -> saved.id == alarm.id && saved.label == title } }) {
            "Alarm persistence failed"
        }
        send("cancel alarm $title")
        check(waitUntil(3000) { activity.model.planConfirmation.hasPending() }) { "Alarm cancellation skipped confirmation" }
        send("cancel")
        check(waitUntil(3000) { !activity.model.planConfirmation.hasPending() })
        check(PlanRepository(app).use { repo -> repo.load().alarms.any { it.id == alarm.id } }) {
            "Cancelled alarm command mutated storage"
        }
        send("cancel alarm $title")
        check(waitUntil(3000) { activity.model.planConfirmation.hasPending() })
        send("confirm")
        check(waitUntil { PlanRepository(app).use { repo -> repo.load().alarms.none { it.id == alarm.id } } }) {
            "Confirmed alarm cancellation failed"
        }
        check(activity.state.alarms.none { it.id == alarm.id }) { "Alarm cancellation failed to refresh UI state" }
        memorySubject = "synthetic " + UUID.randomUUID().toString().filter { it.isLetter() }.take(8) + " phrase"
        send("remember my $memorySubject is blue comet marker")
        check(await(8000) { MemoryRepository(app).use { it.find(memorySubject)?.value == "blue comet marker" } }) {
            "Conversation memory save did not persist; reply=" + activity.state.messages.lastOrNull { !it.mine }?.text + " waiting=" + activity.state.waiting + " pending=" + activity.state.localMemoryPending
        }
        send("what is my $memorySubject")
        check(await(8000) { activity.state.messages.lastOrNull { !it.mine }?.text?.contains("blue comet marker") == true }) {
            "Conversation memory retrieval failed"
        }
        send("forget my $memorySubject")
        check(await(8000) { MemoryRepository(app).use { it.find(memorySubject) == null } }) {
            "Conversation memory delete did not persist"
        }
        check(activity.state.messages.none { it.text.contains("blue comet marker") }) {
            "Deleted memory remained in short-term Conversation context"
        }
        val requestCountAfterLocalCommands = activity.model.aiConfig.requestCount
        val successCountAfterLocalCommands = activity.model.aiConfig.successCount
        check(requestCountAfterLocalCommands == apiCountsBefore[0] && successCountAfterLocalCommands == apiCountsBefore[1]) {
            "Local Only conversation commands changed Gemini counters"
        }
        send("How long to Demo Station?")
        check(activity.state.messages.lastOrNull { !it.mine }?.text?.contains("No route was requested", true) == true &&
            activity.model.aiConfig.requestCount == apiCountsBefore[0]) {
            "Travel Conversation query did not honestly decline to invent route data"
        }
        send("What's the weather today?")
        val weatherReply = activity.state.messages.lastOrNull { !it.mine }?.text.orEmpty()
        check(weatherReply.contains("Synthetic Weather City") && activity.model.aiConfig.requestCount == apiCountsBefore[0] &&
            activity.model.aiConfig.successCount == apiCountsBefore[1]) {
            "Weather Conversation response was empty or changed Gemini counters"
        }
        send("Will it rain tomorrow?")
        val tomorrowReply = activity.state.messages.lastOrNull { !it.mine }?.text.orEmpty()
        check(tomorrowReply.contains("Synthetic Weather City") && tomorrowReply.contains("88%") &&
            activity.model.aiConfig.requestCount == apiCountsBefore[0] && activity.model.aiConfig.successCount == apiCountsBefore[1]) {
            "Conversation did not use cached next-day forecast: $tomorrowReply"
        }
        send("Explain photosynthesis", expectReply = false)
        check(!activity.state.waiting && activity.model.aiConfig.requestCount == apiCountsBefore[0] && activity.model.aiConfig.successCount == apiCountsBefore[1]) {
            "Local Only general message was submitted to Gemini"
        }
        val reminderTitle = "$title reminder"
        val reminder = PlanRepository(app).use {
            it.saveTask(com.cizi.assistant.domain.Task(reminderTitle, 9 * 60, com.cizi.assistant.domain.Rank.NORMAL,
                startDate = java.time.LocalDate.now().plusDays(1), remindBefore = 10))
        }
        reminderId = reminder.id
        com.cizi.assistant.alerts.AlertScheduler.task(app, reminder)
        check(PlanRepository(app).use { repo -> repo.load().tasks.any { it.id == reminder.id && it.remindBefore == 10 } }) {
            "Preparation reminder did not persist"
        }
        val pendingReminder = alertPending(app, "task", reminder.id)
        check(pendingReminder != null) { "Preparation reminder was not scheduled" }
        com.cizi.assistant.alerts.AlertScheduler.cancel(app, "task", reminder.id)
        PlanRepository(app).use { repo -> repo.load().let { com.cizi.assistant.alerts.AlertScheduler.restore(app, it.tasks, it.alarms, it.completed) } }
        check(await(8000) { alertPending(app, "task", reminder.id) != null }) { "Boot receiver did not restore task reminder" }
        return "All primary screen routes, synthetic Weather forecast/advice/stale display, consent-blocked manual search, cached next-day Conversation, mock Gmail schedule toggles, isolated notification/dedup, Local Only, planner/alarm/memory commands, and Conversation state refresh passed."
    } finally {
        if (memorySubject.isNotBlank()) {
            MemoryRepository(app).use { it.find(memorySubject)?.let { row -> it.delete(row.id) } }
        }
        if (reminderId > 0) {
            PlanRepository(app).use { it.deleteTask(reminderId) }
            com.cizi.assistant.alerts.AlertScheduler.cancel(app, "task", reminderId)
        }
        if (alarmId > 0) {
            PlanRepository(app).use { it.deleteAlarm(alarmId) }
            com.cizi.assistant.alerts.AlertScheduler.cancel(app, "alarm", alarmId)
        }
        PlanRepository(app).use { repo ->
            repo.load().tasks.filter { it.title == title || (futureTaskTitle.isNotBlank() && it.title == futureTaskTitle) }
                .forEach { repo.deleteTask(it.id) }
        }
        travelPrefs.edit().clear().apply {
            originalTravelValues.forEach { (key, value) ->
                when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    else -> Unit
                }
            }
            putBoolean("travel_external_allowed", originalTravelConsent)
        }.commit()
        weatherStore.setSnapshot(originalWeatherSnapshot)
        weatherStore.setSelectedLocation(originalWeatherLocation)
        weatherStore.setRequestsAllowed(originalWeatherConsent)
        GmailBriefingScheduler.setEnabled(app, scheduleWasEnabled)
        com.cizi.assistant.gmail.GmailAccountStore(app).setVerified(gmailWasVerified)
        val appearanceEdit = appearance.edit().clear()
        originalAppearance.forEach { (key, value) ->
            when (value) {
                is String -> appearanceEdit.putString(key, value)
                is Boolean -> appearanceEdit.putBoolean(key, value)
                is Int -> appearanceEdit.putInt(key, value)
                is Long -> appearanceEdit.putLong(key, value)
                is Float -> appearanceEdit.putFloat(key, value)
                is Set<*> -> appearanceEdit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        appearanceEdit.commit()
        runOnMainSync { activity.finish() }
        waitForIdleSync()
    }
}

private fun Instrumentation.runIsolatedScheduledBriefing(app: Context): Boolean {
    val manager = app.getSystemService(android.app.NotificationManager::class.java) ?: error("NotificationManager unavailable")
    val alarmManager = app.getSystemService(AlarmManager::class.java) ?: error("AlarmManager unavailable")
    val prefs = app.getSharedPreferences(GmailBriefingScheduler.PREFS, Context.MODE_PRIVATE)
    val testId = System.currentTimeMillis()
    val enabledKey = "test_enabled_$testId"
    val deliveredKey = "delivered_test_$testId"
    val notificationId = 9000 + (testId % 10000).toInt()
    val intent = Intent(app, GmailBriefingReceiver::class.java).apply {
        action = GmailBriefingScheduler.ACTION
        data = Uri.parse("cizi://test-briefing/$testId")
        putExtra("hour", 7)
        putExtra("test_id", testId)
    }
    val operation = PendingIntent.getBroadcast(app, (testId % Int.MAX_VALUE).toInt(), intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    try {
        check(manager.activeNotifications.none { it.id == notificationId }) { "Isolated notification ID already active" }
        prefs.edit().putBoolean(enabledKey, true).remove(deliveredKey).commit()
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 4000, operation)
        check(await(15000) { manager.activeNotifications.any { it.id == notificationId } }) {
            "Isolated AlarmManager briefing did not post"
        }
        val firstPost = manager.activeNotifications.single { it.id == notificationId }.postTime
        check(prefs.getBoolean(deliveredKey, false)) { "Briefing delivery claim was not saved" }
        android.os.SystemClock.sleep(1200)
        operation.send()
        operation.send()
        waitForIdleSync()
        check(manager.activeNotifications.single { it.id == notificationId }.postTime == firstPost) {
            "Duplicate trigger re-posted the isolated briefing"
        }
        return true
    } finally {
        alarmManager.cancel(operation)
        operation.cancel()
        manager.cancel(notificationId)
        prefs.edit().remove(enabledKey).remove(deliveredKey).commit()
    }
}

private fun Instrumentation.await(timeoutMs: Long, predicate: () -> Boolean): Boolean {
    val until = android.os.SystemClock.elapsedRealtime() + timeoutMs
    while (android.os.SystemClock.elapsedRealtime() < until) {
        waitForIdleSync()
        if (runCatching(predicate).getOrDefault(false)) return true
        android.os.SystemClock.sleep(40)
    }
    return runCatching(predicate).getOrDefault(false)
}

private fun find(root: View, predicate: (View) -> Boolean): View? {
    if (predicate(root)) return root
    if (root is ViewGroup) for (index in 0 until root.childCount) find(root.getChildAt(index), predicate)?.let { return it }
    return null
}
private fun briefingPending(context: Context, hour: Int, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
    context, hour, Intent(context, GmailBriefingReceiver::class.java).apply {
        action = GmailBriefingScheduler.ACTION
        data = Uri.parse("cizi://gmail-briefing/$hour")
        putExtra("hour", hour)
    }, flag or PendingIntent.FLAG_IMMUTABLE
)

private fun alertPending(context: Context, kind: String, id: Long): PendingIntent? = PendingIntent.getBroadcast(
    context, "$kind:$id".hashCode(), Intent(context, com.cizi.assistant.alerts.AlertReceiver::class.java).apply {
        action = "com.cizi.assistant.ALERT"
        data = Uri.parse("cizi://alert/$kind/$id")
        putExtra("kind", kind); putExtra("id", id); putExtra("due", 0L)
    }, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
)
