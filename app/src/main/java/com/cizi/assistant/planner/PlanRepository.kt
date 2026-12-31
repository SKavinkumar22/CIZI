package com.cizi.assistant.planner

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import com.cizi.assistant.memory.MemoryCipher
import java.io.File
import java.time.LocalDate

data class PlanSnapshot(val tasks: List<Task>, val completed: Set<Pair<Long, LocalDate>>,
    val alarms: List<Alarm>)

private class PlanDatabase(context: Context, file: String) : SQLiteOpenHelper(context,
    File(context.noBackupFilesDir, file).absolutePath, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE task (id INTEGER PRIMARY KEY, start_date TEXT NOT NULL,
            title BLOB NOT NULL, minute INTEGER NOT NULL CHECK(minute BETWEEN 0 AND 1439),
            rank INTEGER NOT NULL CHECK(rank BETWEEN 0 AND 2), repeat_days INTEGER NOT NULL
            CHECK(repeat_days BETWEEN 0 AND 127), remind_before INTEGER NOT NULL,
            done INTEGER NOT NULL DEFAULT 0 CHECK(done IN (0,1)))""")
        db.execSQL("""CREATE TABLE task_done (task_id INTEGER NOT NULL, date TEXT NOT NULL,
            PRIMARY KEY(task_id,date), FOREIGN KEY(task_id) REFERENCES task(id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE alarm (id INTEGER PRIMARY KEY, minute INTEGER NOT NULL
            CHECK(minute BETWEEN 0 AND 1439), label BLOB NOT NULL, enabled INTEGER NOT NULL
            CHECK(enabled IN (0,1)), repeat_days INTEGER NOT NULL CHECK(repeat_days BETWEEN 0 AND 127))""")
        db.execSQL("CREATE INDEX task_start ON task(start_date)")
        db.execSQL("""CREATE TABLE delivery (kind TEXT NOT NULL, item_id INTEGER NOT NULL,
            due_at INTEGER NOT NULL, PRIMARY KEY(kind,item_id,due_at))""")
    }
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unsupported planner database version $oldVersion")
    }
}

/** Private SQLite. Titles are Keystore encrypted; dates and times remain local metadata. */
class PlanRepository internal constructor(context: Context, file: String) : AutoCloseable {
    constructor(context: Context) : this(context, "cizi-plan.db")
    private val helper = PlanDatabase(context.applicationContext, file)
    private val cipher = MemoryCipher("cizi.planner.aes.v1")

    fun load(): PlanSnapshot {
        val db = helper.readableDatabase
        val tasks = db.query("task", null, null, null, null, null, "id").use { cursor ->
            buildList {
                while(cursor.moveToNext()) add(Task(
                    cipher.decrypt(cursor.getBlob(cursor.getColumnIndexOrThrow("title")), "task"),
                    cursor.getInt(cursor.getColumnIndexOrThrow("minute")),
                    Rank.entries[cursor.getInt(cursor.getColumnIndexOrThrow("rank"))],
                    cursor.getInt(cursor.getColumnIndexOrThrow("done")) == 1,
                    cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    LocalDate.parse(cursor.getString(cursor.getColumnIndexOrThrow("start_date"))),
                    cursor.getInt(cursor.getColumnIndexOrThrow("repeat_days")),
                    cursor.getInt(cursor.getColumnIndexOrThrow("remind_before"))
                ))
            }
        }
        val completed = db.query("task_done", arrayOf("task_id","date"), null, null, null, null, null)
            .use { cursor -> buildSet {
                while(cursor.moveToNext()) add(cursor.getLong(0) to LocalDate.parse(cursor.getString(1)))
            } }
        val alarms = db.query("alarm", null, null, null, null, null, "id").use { cursor ->
            buildList {
                while(cursor.moveToNext()) add(Alarm(
                    cursor.getInt(cursor.getColumnIndexOrThrow("minute")),
                    cipher.decrypt(cursor.getBlob(cursor.getColumnIndexOrThrow("label")), "alarm"),
                    cursor.getInt(cursor.getColumnIndexOrThrow("enabled")) == 1,
                    cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    cursor.getInt(cursor.getColumnIndexOrThrow("repeat_days"))
                ))
            }
        }
        return PlanSnapshot(tasks, completed, alarms)
    }

    private fun validate(task: Task) {
        require(task.title.trim().length in 1..160 && task.startDate != null)
        require(task.minute in 0..1439 && task.repeatDays in 0..127)
        require(task.remindBefore in setOf(0, 10, 30, 60))
    }
    fun saveTask(task: Task): Task {
        validate(task)
        val values = ContentValues().apply {
            put("start_date", task.startDate.toString())
            put("title", cipher.encrypt(task.title.trim(), "task"))
            put("minute", task.minute); put("rank", task.rank.ordinal)
            put("repeat_days", task.repeatDays); put("remind_before", task.remindBefore)
            put("done", if(task.repeatDays == 0 && task.done) 1 else 0)
        }
        val db = helper.writableDatabase
        val id = if(task.id == 0L) db.insertOrThrow("task", null, values)
            else { check(db.update("task", values, "id=?", arrayOf(task.id.toString())) == 1); task.id }
        return task.copy(id=id, title=task.title.trim())
    }
    fun deleteTask(id: Long): Boolean = helper.writableDatabase.delete("task", "id=?",
        arrayOf(id.toString())) == 1
    fun markDone(task: Task, date: LocalDate, done: Boolean): Boolean {
        require(task.id > 0)
        val db = helper.writableDatabase
        if(task.repeatDays == 0) return db.update("task", ContentValues().apply {
            put("done", if(done) 1 else 0)
        }, "id=?", arrayOf(task.id.toString())) == 1
        if(done) db.insertWithOnConflict("task_done", null, ContentValues().apply {
            put("task_id", task.id); put("date", date.toString())
        }, SQLiteDatabase.CONFLICT_IGNORE)
        else db.delete("task_done", "task_id=? AND date=?", arrayOf(task.id.toString(), date.toString()))
        return true
    }
    fun saveAlarm(alarm: Alarm): Alarm {
        require(alarm.label.trim().length in 1..160 && alarm.minute in 0..1439 &&
            alarm.repeatDays in 0..127)
        val values = ContentValues().apply {
            put("minute", alarm.minute); put("label", cipher.encrypt(alarm.label.trim(), "alarm"))
            put("enabled", if(alarm.enabled) 1 else 0); put("repeat_days", alarm.repeatDays)
        }
        val db = helper.writableDatabase
        val id = if(alarm.id == 0L) db.insertOrThrow("alarm", null, values)
            else { check(db.update("alarm", values, "id=?", arrayOf(alarm.id.toString())) == 1); alarm.id }
        return alarm.copy(id=id, label=alarm.label.trim())
    }
    fun deleteAlarm(id: Long): Boolean = helper.writableDatabase.delete("alarm", "id=?",
        arrayOf(id.toString())) == 1
    fun replaceAll(snapshot: PlanSnapshot) {
        require(snapshot.tasks.size <= 2000 && snapshot.alarms.size <= 1000)
        require(snapshot.tasks.map { it.id }.distinct().size == snapshot.tasks.size)
        require(snapshot.alarms.map { it.id }.distinct().size == snapshot.alarms.size)
        snapshot.tasks.forEach { validate(it); require(it.id > 0) }
        snapshot.alarms.forEach { require(it.id > 0 && it.minute in 0..1439 &&
            it.label.trim().length in 1..160 && it.repeatDays in 0..127) }
        val taskIds = snapshot.tasks.map { it.id }.toSet()
        require(snapshot.completed.all { (id, _) -> id in taskIds })
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("task_done", null, null)
            db.delete("delivery", null, null)
            db.delete("alarm", null, null)
            db.delete("task", null, null)
            snapshot.tasks.forEach { task ->
                db.insertOrThrow("task", null, ContentValues().apply {
                    put("id", task.id); put("start_date", task.startDate.toString())
                    put("title", cipher.encrypt(task.title.trim(), "task"))
                    put("minute", task.minute); put("rank", task.rank.ordinal)
                    put("repeat_days", task.repeatDays); put("remind_before", task.remindBefore)
                    put("done", if (task.repeatDays == 0 && task.done) 1 else 0)
                })
            }
            snapshot.completed.forEach { (id, date) ->
                db.insertOrThrow("task_done", null, ContentValues().apply {
                    put("task_id", id); put("date", date.toString())
                })
            }
            snapshot.alarms.forEach { alarm ->
                db.insertOrThrow("alarm", null, ContentValues().apply {
                    put("id", alarm.id); put("minute", alarm.minute)
                    put("label", cipher.encrypt(alarm.label.trim(), "alarm"))
                    put("enabled", if (alarm.enabled) 1 else 0); put("repeat_days", alarm.repeatDays)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun claimDelivery(kind: String, id: Long, dueAt: Long): Boolean {
        require(kind in setOf("task", "alarm") && id > 0 && dueAt > 0)
        return helper.writableDatabase.insertWithOnConflict("delivery", null, ContentValues().apply {
            put("kind", kind); put("item_id", id); put("due_at", dueAt)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }
    override fun close() = helper.close()
}
