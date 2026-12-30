package com.cizi.assistant.memory

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File
import java.security.KeyStore
import java.util.UUID
import com.cizi.assistant.domain.Screen

/** Platform-only smoke suite. A unique test database and Keystore alias are cleaned up on exit. */
class MemoryDeviceChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val namespace = "memory-test-" + UUID.randomUUID()
        val file = "$namespace.db"
        val app = targetContext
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
            val deviceReport = runConversationAndBriefingChecks(app)
            passed = true
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            result.putString("stream", "Native memory SQLite/Keystore and device checks passed in $elapsed ms.\n$deviceReport\n")
        } catch (error: Exception) {
            result.putString("stream", "Device acceptance failed: ${error.javaClass.simpleName}: ${error.message}\n")
        } finally {
            android.database.sqlite.SQLiteDatabase.deleteDatabase(File(app.noBackupFilesDir, file))
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(namespace) }
            finish(if (passed) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
        }
    }
}
