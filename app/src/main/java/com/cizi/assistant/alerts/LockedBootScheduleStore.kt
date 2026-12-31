package com.cizi.assistant.alerts

import android.content.Context

/** Device-encrypted schedule index contains only opaque row IDs and due epochs, never user labels. */
data class LockedSchedule(val kind: String, val id: Long, val dueTimes: List<Long>)
data class LockedDelivery(val kind: String, val id: Long, val due: Long)

class LockedBootScheduleStore(context: Context) {
    private val prefs = context.applicationContext.createDeviceProtectedStorageContext()
        .getSharedPreferences("cizi_locked_schedule_v1", Context.MODE_PRIVATE)

    @Synchronized fun replace(kind: String, id: Long, dueTimes: List<Long>) {
        require(kind == "task" || kind == "alarm")
        require(id > 0)
        val key = key(kind, id)
        if (dueTimes.isEmpty()) prefs.edit().remove(key).commit()
        else prefs.edit().putString(key, dueTimes.distinct().sorted().take(MAX_OCCURRENCES).joinToString(",")).commit()
    }

    @Synchronized fun remove(kind: String, id: Long) { prefs.edit().remove(key(kind, id)).remove(key("delivered_$kind", id)).commit() }

    @Synchronized fun all(): List<LockedSchedule> = prefs.all.entries.mapNotNull { (name, raw) ->
        if (!name.startsWith(ENTRY_PREFIX) || raw !is String) return@mapNotNull null
        val pieces = name.removePrefix(ENTRY_PREFIX).split(':', limit = 2)
        val kind = pieces.getOrNull(0) ?: return@mapNotNull null
        val id = pieces.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        if (kind !in setOf("task", "alarm") || id <= 0) return@mapNotNull null
        val times = raw.split(',').mapNotNull(String::toLongOrNull).filter { it > 0 }.distinct().sorted()
        if (times.isEmpty()) null else LockedSchedule(kind, id, times)
    }

    @Synchronized fun claim(kind: String, id: Long, due: Long): Boolean {
        val entryKey = key(kind, id)
        val times = prefs.getString(entryKey, null)?.split(',')?.mapNotNull(String::toLongOrNull).orEmpty()
        if (due !in times) return false
        val remaining = times.filterNot { it == due }
        prefs.edit().putString(key("delivered_$kind", id), due.toString())
            .apply { if (remaining.isEmpty()) remove(entryKey) else putString(entryKey, remaining.joinToString(",")) }
            .commit()
        return true
    }

    @Synchronized fun next(kind: String, id: Long): Long? = prefs.getString(key(kind, id), null)
        ?.split(',')?.mapNotNull(String::toLongOrNull)?.minOrNull()

    @Synchronized fun delivery(kind: String, id: Long): Long? = prefs.getString(key("delivered_$kind", id), null)?.toLongOrNull()

    @Synchronized fun consumeDelivered(): List<LockedDelivery> {
        val delivered = prefs.all.entries.mapNotNull { (name, raw) ->
            if (!name.startsWith(DELIVERED_PREFIX)) return@mapNotNull null
            val parts = name.removePrefix(DELIVERED_PREFIX).split(':', limit = 2)
            val kind = parts.getOrNull(0)?.removePrefix("delivered_") ?: return@mapNotNull null
            val id = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            val due = (raw as? String)?.toLongOrNull() ?: return@mapNotNull null
            if (kind !in setOf("task", "alarm")) null else LockedDelivery(kind, id, due)
        }
        prefs.edit().apply { delivered.forEach { remove(key("delivered_${it.kind}", it.id)) } }.commit()
        return delivered
    }

    private fun key(kind: String, id: Long) = ENTRY_PREFIX + "$kind:$id"
    private companion object {
        const val ENTRY_PREFIX = "event:"
        const val DELIVERED_PREFIX = "event:delivered_"
        const val MAX_OCCURRENCES = 32
    }
}
