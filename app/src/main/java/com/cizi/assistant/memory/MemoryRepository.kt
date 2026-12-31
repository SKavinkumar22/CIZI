package com.cizi.assistant.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class MemoryCipher(private val alias: String) {

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Memory key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    fun encrypt(value: String, subject: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(subject.toByteArray(Charsets.UTF_8))
        return cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
    }

    fun decrypt(blob: ByteArray, subject: String): String {
        require(blob.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        cipher.updateAAD(subject.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(blob, 12, blob.size - 12).toString(Charsets.UTF_8)
    }
}

internal class MemoryDatabase(context: Context, file: String) : SQLiteOpenHelper(
    context, File(context.noBackupFilesDir, file).absolutePath, null, 1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE memory (
          id INTEGER PRIMARY KEY, category TEXT NOT NULL, subject TEXT NOT NULL UNIQUE,
          value BLOB NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL,
          source TEXT NOT NULL, sensitivity TEXT NOT NULL DEFAULT 'private',
          external_sharing INTEGER NOT NULL DEFAULT 0 CHECK(external_sharing=0))""")
        db.execSQL("CREATE INDEX memory_category_updated ON memory(category, updated)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("No supported memory migration from version $oldVersion to $newVersion")
    }
}

class MemoryRepository internal constructor(context: Context, file: String, alias: String) : AutoCloseable {
    constructor(context: Context) : this(context, "cizi-memory.db", "cizi.memory.aes.v1")
    private val helper = MemoryDatabase(context.applicationContext, file)
    private val cipher = MemoryCipher(alias)

    fun count(): Long = android.database.DatabaseUtils.queryNumEntries(helper.readableDatabase, "memory")

    fun list(category: Category? = null, query: String = "", limit: Int = 40): List<Memory> {
        val terms = MemoryPolicy.key(query).split(' ').filter { it.isNotEmpty() }.take(6)
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (category != null) { where += "category=?"; args += category.name }
        for (term in terms) {
            where += "(subject LIKE ? OR category LIKE ?)"
            args += "%$term%"
            args += "%$term%"
        }
        return read(where.joinToString(" AND ").ifEmpty { null }, args, limit)
    }

    fun find(subject: String): Memory? {
        val key = MemoryPolicy.key(subject)
        if (key.length !in 2..80) return null
        return read("subject=?", listOf(key), 1).firstOrNull()
    }

    private fun read(where: String?, args: List<String>, limit: Int): List<Memory> =
        helper.readableDatabase.query("memory", null, where, args.toTypedArray(), null, null,
            "updated DESC, id DESC", limit.coerceIn(1, 2000).toString()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val subject = cursor.getString(cursor.getColumnIndexOrThrow("subject"))
                    add(Memory(
                        cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        Category.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("category"))),
                        subject, cipher.decrypt(cursor.getBlob(cursor.getColumnIndexOrThrow("value")), subject),
                        cursor.getLong(cursor.getColumnIndexOrThrow("created")),
                        cursor.getLong(cursor.getColumnIndexOrThrow("updated")),
                        cursor.getString(cursor.getColumnIndexOrThrow("source"))
                    ))
                }
            }
        }

    fun save(subject: String, value: String, category: Category, source: String, id: Long? = null): Boolean {
        MemoryPolicy.validate(subject, value)
        val key = MemoryPolicy.key(subject)
        val now = System.currentTimeMillis()
        return transaction { db ->
            val collision = db.query("memory", arrayOf("id"), "subject=?", arrayOf(key), null, null, null)
                .use { if (it.moveToFirst()) it.getLong(0) else null }
            if (collision != null && collision != id) return@transaction false
            val values = ContentValues().apply {
                put("subject", key)
                put("category", category.name)
                put("value", cipher.encrypt(value.trim(), key))
                put("updated", now)
                put("source", source)
            }
            if (id == null) {
                values.put("created", now)
                db.insertOrThrow("memory", null, values) >= 0
            } else db.update("memory", values, "id=?", arrayOf(id.toString())) == 1
        }
    }

    fun exportAll(): List<Memory> = read(null, emptyList(), 2000)

    fun replaceAll(records: List<Memory>) {
        require(records.size <= 2000)
        require(records.map { it.id }.distinct().size == records.size)
        require(records.map { MemoryPolicy.key(it.subject) }.distinct().size == records.size)
        records.forEach {
            MemoryPolicy.validate(it.subject, it.value)
            require(it.id > 0 && it.created >= 0 && it.updated >= it.created)
            require(it.source.length <= 40)
        }
        transaction { db ->
            db.delete("memory", null, null)
            records.forEach { item ->
                val subject = MemoryPolicy.key(item.subject)
                db.insertOrThrow("memory", null, ContentValues().apply {
                    put("id", item.id); put("category", item.category.name); put("subject", subject)
                    put("value", cipher.encrypt(item.value.trim(), subject))
                    put("created", item.created); put("updated", item.updated)
                    put("source", item.source.take(40)); put("sensitivity", "private")
                    put("external_sharing", 0)
                })
            }
        }
    }

    fun delete(id: Long): Boolean = transaction {
        it.delete("memory", "id=?", arrayOf(id.toString())) == 1
    }

    fun clear(): Int = transaction { it.delete("memory", null, null) }

    private fun <T> transaction(operation: (SQLiteDatabase) -> T): T {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val result = operation(db)
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    override fun close() = helper.close()
}
