package com.cizi.assistant.backup

import com.cizi.assistant.ai.Json
import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import com.cizi.assistant.memory.Category
import com.cizi.assistant.memory.Memory
import com.cizi.assistant.memory.MemoryPolicy
import com.cizi.assistant.planner.PlanSnapshot
import java.time.LocalDate

internal data class BackupVoice(
    val language: Int, val voice: String, val english: String, val tamil: String,
    val rate: Float, val pitch: Float, val volume: Float, val pronunciation: String, val automatic: Boolean
)
internal data class BackupSettings(
    val name: String, val onboarded: Boolean, val reduced: Boolean, val options: Map<String, Int>, val voice: BackupVoice
)
internal data class PersonalBackupData(val memories: List<Memory>, val plan: PlanSnapshot, val settings: BackupSettings)

/** Versioned allowlist document. Auth tokens, API credentials and provider-consent state
 * have no representation here and therefore cannot accidentally enter a backup. */
internal object PersonalBackupDocument {
    private const val VERSION = 1
    private val optionKeys = setOf("theme", "language", "voice")
    fun encode(data: PersonalBackupData): ByteArray {
        validate(data)
        val v = data.settings.voice
        val json = buildString {
            append("{\"version\":$VERSION,\"memories\":[")
            append(data.memories.joinToString(",") { m -> "{\"id\":${m.id},\"category\":${Json.quote(m.category.name)},\"subject\":${Json.quote(m.subject)},\"value\":${Json.quote(m.value)},\"created\":${m.created},\"updated\":${m.updated},\"source\":${Json.quote(m.source)}}" })
            append("],\"tasks\":[")
            append(data.plan.tasks.joinToString(",") { t -> "{\"id\":${t.id},\"title\":${Json.quote(t.title)},\"minute\":${t.minute},\"rank\":${t.rank.ordinal},\"done\":${t.done},\"date\":${Json.quote(t.startDate.toString())},\"repeat\":${t.repeatDays},\"remind\":${t.remindBefore}}" })
            append("],\"completed\":[")
            append(data.plan.completed.joinToString(",") { (id,date) -> "[$id,${Json.quote(date.toString())}]" })
            append("],\"alarms\":[")
            append(data.plan.alarms.joinToString(",") { a -> "{\"id\":${a.id},\"minute\":${a.minute},\"label\":${Json.quote(a.label)},\"enabled\":${a.enabled},\"repeat\":${a.repeatDays}}" })
            append("],\"settings\":{\"name\":${Json.quote(data.settings.name)},\"onboarded\":${data.settings.onboarded},\"reduced\":${data.settings.reduced},\"options\":{")
            append(data.settings.options.filterKeys { it in optionKeys }.entries.joinToString(",") { "${Json.quote(it.key)}:${it.value}" })
            append("},\"voice\":{\"language\":${v.language},\"voice\":${Json.quote(v.voice)},\"english\":${Json.quote(v.english)},\"tamil\":${Json.quote(v.tamil)},\"rate\":${v.rate},\"pitch\":${v.pitch},\"volume\":${v.volume},\"pronunciation\":${Json.quote(v.pronunciation)},\"automatic\":${v.automatic}}}}")
        }
        return json.toByteArray(Charsets.UTF_8).also { require(it.size <= 10 * 1024 * 1024) }
    }

    fun decode(bytes: ByteArray): PersonalBackupData {
        require(bytes.size <= 10 * 1024 * 1024)
        val root = Json.parse(bytes.toString(Charsets.UTF_8)) as Map<*, *>
        require(number(root["version"]).toInt() == VERSION) { "Unsupported CIZI backup version." }
        val memories = array(root["memories"]).map { raw ->
            val x = obj(raw); Memory(number(x["id"]).toLong(), Category.valueOf(str(x["category"])), str(x["subject"]), str(x["value"]), number(x["created"]).toLong(), number(x["updated"]).toLong(), str(x["source"]))
        }
        val tasks = array(root["tasks"]).map { raw ->
            val x = obj(raw); Task(str(x["title"]), number(x["minute"]).toInt(), Rank.entries.getOrNull(number(x["rank"]).toInt()) ?: error("Invalid task priority."), bool(x["done"]), number(x["id"]).toLong(), LocalDate.parse(str(x["date"])), number(x["repeat"]).toInt(), number(x["remind"]).toInt())
        }
        val completed = array(root["completed"]).map { raw -> val pair = array(raw); require(pair.size == 2); number(pair[0]).toLong() to LocalDate.parse(str(pair[1])) }.toSet()
        val alarms = array(root["alarms"]).map { raw -> val x = obj(raw); Alarm(number(x["minute"]).toInt(), str(x["label"]), bool(x["enabled"]), number(x["id"]).toLong(), number(x["repeat"]).toInt()) }
        val s = obj(root["settings"]); val voice = obj(s["voice"]); val options = obj(s["options"]).mapNotNull { (k,v) -> if(k is String && k in optionKeys) k to number(v).toInt() else null }.toMap()
        val settings = BackupSettings(str(s["name"]), bool(s["onboarded"]), bool(s["reduced"]), options,
            BackupVoice(number(voice["language"]).toInt(), str(voice["voice"]), str(voice["english"]), str(voice["tamil"]), number(voice["rate"]).toFloat(), number(voice["pitch"]).toFloat(), number(voice["volume"]).toFloat(), str(voice["pronunciation"]), bool(voice["automatic"])))
        return PersonalBackupData(memories, PlanSnapshot(tasks, completed, alarms), settings).also(::validate)
    }

    private fun validate(data: PersonalBackupData) {
        require(data.memories.size <= 2000 && data.plan.tasks.size <= 2000 && data.plan.alarms.size <= 1000)
        require(data.settings.name.length <= 32 && data.settings.voice.voice.length <= 128 && data.settings.voice.english.length <= 128 && data.settings.voice.tamil.length <= 128 && data.settings.voice.pronunciation.length <= 80)
        require(data.settings.voice.rate in .75f..1.25f && data.settings.voice.pitch in .8f..1.2f && data.settings.voice.volume in 0f..1f)
        require(data.settings.options.keys.all { it in optionKeys } && data.settings.options.values.all { it in 0..20 })
        data.memories.forEach { MemoryPolicy.validate(it.subject, it.value); require(it.id > 0 && it.source.length <= 40 && it.created >= 0 && it.updated >= it.created) }
        require(data.memories.map { it.id }.distinct().size == data.memories.size)
        require(data.memories.map { MemoryPolicy.key(it.subject) }.distinct().size == data.memories.size)
        data.plan.tasks.forEach { require(it.id > 0 && it.title.trim().length in 1..160 && it.minute in 0..1439 && it.repeatDays in 0..127 && it.remindBefore in setOf(0,10,30,60) && it.startDate != null) }
        require(data.plan.tasks.map { it.id }.distinct().size == data.plan.tasks.size)
        require(data.plan.alarms.all { it.id > 0 && it.minute in 0..1439 && it.label.trim().length in 1..160 && it.repeatDays in 0..127 })
        require(data.plan.alarms.map { it.id }.distinct().size == data.plan.alarms.size)
        require(data.plan.completed.all { (id, _) -> data.plan.tasks.any { it.id == id } })
    }
    private fun obj(v: Any?) = v as? Map<*, *> ?: error("Invalid backup object.")
    private fun array(v: Any?) = v as? List<*> ?: error("Invalid backup list.")
    private fun str(v: Any?) = v as? String ?: error("Invalid backup text.")
    private fun bool(v: Any?) = v as? Boolean ?: error("Invalid backup flag.")
    private fun number(v: Any?) = v as? Number ?: error("Invalid backup number.")
}
