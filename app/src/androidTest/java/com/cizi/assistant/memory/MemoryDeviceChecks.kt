package com.cizi.assistant.memory

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File
import java.security.KeyStore
import java.util.UUID
import com.cizi.assistant.domain.Screen
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.alerts.AlertScheduler
import com.cizi.assistant.planner.PlanRepository
import java.time.LocalDateTime
import java.time.ZoneId

/** Platform-only smoke suite. A unique test database and Keystore alias are cleaned up on exit. */
class MemoryDeviceChecks : Instrumentation() {
    private var launchArguments: Bundle? = null
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        check(targetContext.packageName == "com.cizi.assistant.dev") {
            "Safety stop: device checks may run only against com.cizi.assistant.dev; personal app is protected."
        }
        launchArguments = arguments
        start()
    }


    private fun runDailyUseAlarmScenario(app: android.content.Context, scenario: String, args: Bundle): String {
        val repo = PlanRepository(app)
        if (scenario == "prepare") {
            var savedId = 0L
            try {
                val label = "CIZI_TEST_ALARM_" + UUID.randomUUID().toString().take(10)
                val candidate = LocalDateTime.now().plusMinutes(8).withSecond(0).withNano(0)
                val alarm = repo.use {
                    it.saveAlarm(Alarm(candidate.hour * 60 + candidate.minute, label, enabled = true, repeatDays = 0))
                }
                savedId = alarm.id
                val due = checkNotNull(AlertScheduler.nextAlarm(alarm))
                AlertScheduler.alarm(app, alarm)
                val pending = android.app.PendingIntent.getBroadcast(app, "alarm:${alarm.id}".hashCode(),
                    android.content.Intent(app, com.cizi.assistant.alerts.AlertReceiver::class.java).apply {
                        action = "com.cizi.assistant.ALERT"
                        data = android.net.Uri.parse("cizi://alert/alarm/${alarm.id}")
                        putExtra("kind", "alarm"); putExtra("id", alarm.id); putExtra("due", due)
                    }, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
                check(pending != null) { "AlarmManager PendingIntent missing" }
                val dueLocal = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(due), ZoneId.systemDefault())
                return "Synthetic alarm ready: id=${alarm.id}; label=$label; due=$dueLocal; repeat=off"
            } catch (error: Exception) {
                if (savedId > 0) {
                    repo.use { it.deleteAlarm(savedId) }
                    AlertScheduler.cancel(app, "alarm", savedId)
                }
                throw error
            }
        }
        if (scenario == "cleanup") {
            val id = checkNotNull(args.getString("alarm_id")?.toLongOrNull()) { "Synthetic alarm id missing" }
            val alarm = repo.use { it.load().alarms.firstOrNull { row -> row.id == id } }
            if (alarm != null) {
                check(alarm.label.startsWith("CIZI_TEST_ALARM_")) { "Refusing to remove a non-test alarm" }
                repo.use { it.deleteAlarm(id) }
                AlertScheduler.cancel(app, "alarm", id)
                app.getSystemService(android.app.NotificationManager::class.java)?.cancel("alarm:$id".hashCode())
            }
            return "Synthetic alarm cleaned: id=$id; existed=${alarm != null}"
        }
        if (scenario == "rearm-missed") {
            val dueLocal = LocalDateTime.now().minusMinutes(2).withSecond(0).withNano(0)
            val due = dueLocal.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val id = System.currentTimeMillis().coerceAtLeast(1)
            val alarm = Alarm(dueLocal.hour * 60 + dueLocal.minute, "CIZI_TEST_ALARM_REARM", true, id, 0)
            try {
                AlertScheduler.restoreMissedAfterBoot(app, emptyList(), listOf(alarm), emptySet(),
                    listOf(com.cizi.assistant.alerts.LockedSchedule("alarm", id, listOf(due))), System.currentTimeMillis())
                val pending = android.app.PendingIntent.getBroadcast(app, "alarm:$id".hashCode(),
                    android.content.Intent(app, com.cizi.assistant.alerts.AlertReceiver::class.java).apply {
                        action = "com.cizi.assistant.ALERT"; data = android.net.Uri.parse("cizi://alert/alarm/$id")
                    }, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE)
                check(pending != null) { "Missed alarm was not re-armed" }
                return "Synthetic missed alarm re-arm passed; software PendingIntent present; no user alarm record was saved."
            } finally { AlertScheduler.cancel(app, "alarm", id) }
        }
        if (scenario == "verify") {
            val id = checkNotNull(args.getString("alarm_id")?.toLongOrNull()) { "Synthetic alarm id missing" }
            val alarm = repo.use { it.load().alarms.firstOrNull { row -> row.id == id } }
            check(alarm == null || alarm.label.startsWith("CIZI_TEST_ALARM_")) { "Refusing to inspect a non-test alarm" }
            val file = File(app.noBackupFilesDir, "cizi-plan.db")
            val database = android.database.sqlite.SQLiteDatabase.openDatabase(file.absolutePath, null,
                android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val deliveryTimes = try {
                database.rawQuery("SELECT due_at FROM delivery WHERE kind='alarm' AND item_id=? ORDER BY due_at",
                    arrayOf(id.toString())).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                }
            } finally { database.close() }
            val pending = android.app.PendingIntent.getBroadcast(app, "alarm:$id".hashCode(),
                android.content.Intent(app, com.cizi.assistant.alerts.AlertReceiver::class.java).apply {
                    action = "com.cizi.assistant.ALERT"; data = android.net.Uri.parse("cizi://alert/alarm/$id")
                }, android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE) != null
            val posted = app.getSystemService(android.app.NotificationManager::class.java)
                ?.activeNotifications?.any { it.id == "alarm:$id".hashCode() } == true
            return "Synthetic alarm state: exists=${alarm != null}; enabled=${alarm?.enabled}; deliveryClaims=${deliveryTimes.map { LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), ZoneId.systemDefault()) }}; PendingIntent=$pending; notificationActive=$posted"
        }
        error("Unsupported synthetic alarm scenario")
    }

    override fun onStart() {
        val namespace = "memory-test-" + UUID.randomUUID()
        val file = "$namespace.db"
        val app = targetContext
        val args = launchArguments
        val backupScenario = args?.getString("synthetic_backup")
        if (backupScenario == "roundtrip") {
            val memoryFile = "backup-test-${UUID.randomUUID()}.db"
            val planFile = "backup-plan-${UUID.randomUUID()}.db"
            val alias = "backup-test-${UUID.randomUUID()}"
            val report = Bundle()
            val outcome = runCatching {
                val memory = MemoryRepository(app, memoryFile, alias)
                val plan = PlanRepository(app, planFile)
                try {
                    check(memory.save("synthetic backup subject", "synthetic backup value", Category.PREFERENCE, "test"))
                    val date = java.time.LocalDate.now().plusDays(1)
                    val task = plan.saveTask(com.cizi.assistant.domain.Task("synthetic backup task", 510,
                        com.cizi.assistant.domain.Rank.NORMAL, id = 0, startDate = date, repeatDays = 62, remindBefore = 10))
                    val alarm = plan.saveAlarm(Alarm(540, "synthetic backup alarm", true, repeatDays = 127))
                    val original = plan.load().copy(completed = setOf(task.id to date))
                    plan.replaceAll(original)
                    val manager = com.cizi.assistant.backup.PersonalBackupManager(app, memory, plan)
                    val pass = "synthetic-backup-passphrase".toCharArray()
                    val archive = manager.create(pass)
                    memory.replaceAll(emptyList()); plan.replaceAll(com.cizi.assistant.planner.PlanSnapshot(emptyList(), emptySet(), emptyList()))
                    val restored = manager.restore(archive, "synthetic-backup-passphrase".toCharArray())
                    check(memory.find("synthetic backup subject")?.value == "synthetic backup value")
                    check(restored.tasks.single().title == "synthetic backup task" && restored.tasks.single().repeatDays == 62)
                    check(restored.completed.contains(task.id to date))
                    check(restored.alarms.single().id == alarm.id && restored.alarms.single().label == "synthetic backup alarm")
                    check(runCatching { manager.restore(archive, "incorrect-synthetic-passphrase".toCharArray()) }.isFailure)
                    check(memory.find("synthetic backup subject") != null && plan.load().tasks.size == 1)
                    "Synthetic encrypted backup/restore, recurrence, alarm, memory and wrong-passphrase non-mutation passed."
                } finally {
                    memory.close(); plan.close()
                    android.database.sqlite.SQLiteDatabase.deleteDatabase(File(app.noBackupFilesDir, memoryFile))
                    android.database.sqlite.SQLiteDatabase.deleteDatabase(File(app.noBackupFilesDir, planFile))
                    KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
                }
            }
            report.putString("stream", outcome.getOrElse { "Synthetic backup test failed: ${it.javaClass.simpleName}" })
            finish(if (outcome.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
            return
        }
        val scenario = args?.getString("daily_use_alarm")
        if (scenario != null) {
            val result = Bundle()
            val outcome = runCatching { runDailyUseAlarmScenario(app, scenario, checkNotNull(args)) }
            result.putString("stream", outcome.getOrElse { "Synthetic alarm scenario failed: ${it.javaClass.simpleName}" })
            finish(if (outcome.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
            return
        }
        val result = Bundle()
        var passed = false
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            val db = File(app.noBackupFilesDir, file)
            MemoryRepository(app, file, namespace).use { repo ->
                check(repo.save("programming preference", "SyntheticKotlin", Category.PREFERENCE, "test"))
                check(!repo.save("preferred programming language", "Other", Category.PREFERENCE, "test"))
                check(repo.count() == 1L)
                check(repo.list(Category.GOAL).isEmpty())
                check(repo.list(query = "programming").single().value == "SyntheticKotlin")
                check(repo.respond(MemoryIntent.Find("programming preference")).contains("SyntheticKotlin"))
                check(repo.respond(MemoryIntent.Save("programming preference", "changed", true)).contains("updated"))
                check(repo.find("programming preference")?.value == "changed")
            }
            MemoryRepository(app, file, namespace).use { repo ->
                val row = checkNotNull(repo.find("programming preference"))
                check(row.value == "changed")
                check(!db.readBytes().toString(Charsets.ISO_8859_1).contains("SyntheticKotlin"))
                check(!db.readBytes().toString(Charsets.ISO_8859_1).contains("changed"))
                check(repo.delete(row.id))
                check(repo.find("programming preference") == null)
                check(repo.clear() == 0)
            }
            MemoryDatabase(app, file).use { helper ->
                val database = helper.writableDatabase
                database.beginTransaction()
                try {
                    database.execSQL("INSERT INTO memory(category,subject,value,created,updated,source) VALUES('GENERAL','rollback',X'00',0,0,'test')")
                } finally { database.endTransaction() }
                check(android.database.DatabaseUtils.queryNumEntries(database, "memory") == 0L)
                check(runCatching { helper.onUpgrade(database, 1, 2) }.isFailure)
                check(database.version == 1)
                check(runCatching {
                    database.execSQL("INSERT INTO memory(category,subject,value,created,updated,source,external_sharing) VALUES('GENERAL','sharing',X'00',0,0,'test',1)")
                }.isFailure)
            }
            val bootStore = com.cizi.assistant.alerts.LockedBootScheduleStore(app)
            val syntheticBootId = System.currentTimeMillis().coerceAtLeast(1)
            val firstDue = System.currentTimeMillis() + 60_000L
            val secondDue = firstDue + 86_400_000L
            try {
                bootStore.replace("alarm", syntheticBootId, listOf(firstDue, secondDue))
                check(bootStore.all().any { it.id == syntheticBootId && it.dueTimes == listOf(firstDue, secondDue) })
                check(bootStore.claim("alarm", syntheticBootId, firstDue))
                check(!bootStore.claim("alarm", syntheticBootId, firstDue))
                check(bootStore.delivery("alarm", syntheticBootId) == firstDue)
                check(bootStore.next("alarm", syntheticBootId) == secondDue)
            } finally { bootStore.remove("alarm", syntheticBootId) }
            val weatherReport = runWeatherStoreChecks(app)
            val deviceReport = runConversationAndBriefingChecks(app)
            passed = true
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            result.putString("stream", "Native memory/Keystore, weather persistence, and device checks passed in $elapsed ms.\n$weatherReport\n$deviceReport\n")
        } catch (error: Exception) {
            result.putString("stream", "Device acceptance failed: ${error.javaClass.simpleName}: ${error.message}\n")
        } finally {
            android.database.sqlite.SQLiteDatabase.deleteDatabase(File(app.noBackupFilesDir, file))
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(namespace) }
            finish(if (passed) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
        }
    }
}
