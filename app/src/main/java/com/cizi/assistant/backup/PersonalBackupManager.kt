package com.cizi.assistant.backup

import android.content.Context
import com.cizi.assistant.memory.MemoryRepository
import com.cizi.assistant.planner.PlanRepository
import com.cizi.assistant.planner.PlanSnapshot
import com.cizi.assistant.storage.Preferences

/** Creates/restores user-selected encrypted archives. Restore validates the entire document
 * first and rolls repositories back to their prior snapshots if any write fails. */
class PersonalBackupManager private constructor(
    context: Context, private val injectedMemory: MemoryRepository?, private val injectedPlan: PlanRepository?, @Suppress("UNUSED_PARAMETER") isolated: Boolean
) {
    constructor(context: Context) : this(context, null, null, false)
    internal constructor(context: Context, memory: MemoryRepository, plan: PlanRepository) : this(context, memory, plan, false)
    private val app = context.applicationContext

    private fun <T> withRepositories(block: (MemoryRepository, PlanRepository) -> T): T {
        val memory = injectedMemory ?: MemoryRepository(app)
        val plan = injectedPlan ?: PlanRepository(app)
        return try { block(memory, plan) } finally {
            if (injectedMemory == null) memory.close()
            if (injectedPlan == null) plan.close()
        }
    }

    fun create(passphrase: CharArray): ByteArray = withRepositories { memory, plan ->
            val appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
            val voice = app.getSharedPreferences("voice_audio", Context.MODE_PRIVATE)
            val settings = BackupSettings(
                Preferences(app).name,
                Preferences(app).onboarded,
                Preferences(app).reduced,
                listOf("theme", "language", "voice").associateWith { appearance.getInt(it, 0) },
                BackupVoice(voice.getInt("language", 0), voice.getString("voice", "").orEmpty(),
                    voice.getString("english_voice", "").orEmpty(), voice.getString("tamil_voice", "").orEmpty(),
                    voice.getFloat("rate", 1f), voice.getFloat("pitch", 1f), voice.getFloat("volume", 1f),
                    voice.getString("pronunciation", "").orEmpty(), voice.getBoolean("automatic", false))
            )
            val plain = PersonalBackupDocument.encode(PersonalBackupData(memory.exportAll(), plan.load(), settings))
            try { EncryptedBackupCodec.encrypt(plain, passphrase) } finally { plain.fill(0) }
    }

    fun restore(encoded: ByteArray, passphrase: CharArray): PlanSnapshot {
        val plain = EncryptedBackupCodec.decrypt(encoded, passphrase)
        val incoming = try { PersonalBackupDocument.decode(plain) } finally { plain.fill(0) }
        return withRepositories { memory, plan ->
            val oldMemories = memory.exportAll()
            val oldPlan = plan.load()
            val oldSettings = captureSettings()
            try {
                // Both repositories validate before mutation. SQLite replacement in each is transactional.
                plan.replaceAll(incoming.plan)
                memory.replaceAll(incoming.memories)
                check(writeSettings(incoming.settings)) { "Could not save restored preferences." }
                incoming.plan
            } catch (failure: Exception) {
                runCatching { plan.replaceAll(oldPlan) }
                runCatching { memory.replaceAll(oldMemories) }
                runCatching { writeSettings(oldSettings) }
                throw failure
            }
        }
    }

    private fun captureSettings(): BackupSettings {
        val appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val voice = app.getSharedPreferences("voice_audio", Context.MODE_PRIVATE)
        return BackupSettings(appearance.getString("name", "").orEmpty(), appearance.getBoolean("ready", false), appearance.getBoolean("reduce", false),
            listOf("theme", "language", "voice").associateWith { appearance.getInt(it, 0) },
            BackupVoice(voice.getInt("language", 0), voice.getString("voice", "").orEmpty(), voice.getString("english_voice", "").orEmpty(), voice.getString("tamil_voice", "").orEmpty(), voice.getFloat("rate", 1f), voice.getFloat("pitch", 1f), voice.getFloat("volume", 1f), voice.getString("pronunciation", "").orEmpty(), voice.getBoolean("automatic", false)))
    }

    private fun writeSettings(value: BackupSettings): Boolean {
        val appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit()
            .putString("name", value.name).putBoolean("ready", value.onboarded).putBoolean("reduce", value.reduced)
        value.options.forEach { (key, index) -> if (key in setOf("theme", "language", "voice")) appearance.putInt(key, index) }
        val a = appearance.commit()
        val v = value.voice
        val voice = app.getSharedPreferences("voice_audio", Context.MODE_PRIVATE).edit()
            .putInt("language", v.language).putString("voice", v.voice).putString("english_voice", v.english)
            .putString("tamil_voice", v.tamil).putFloat("rate", v.rate).putFloat("pitch", v.pitch)
            .putFloat("volume", v.volume).putString("pronunciation", v.pronunciation)
            .putBoolean("automatic", v.automatic).commit()
        return a && voice
    }
}
