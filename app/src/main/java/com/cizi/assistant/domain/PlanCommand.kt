package com.cizi.assistant.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface PlanCommand {
    data class AddTask(val title: String, val date: LocalDate, val minute: Int) : PlanCommand
    data object ListTasks : PlanCommand
    data class CompleteTask(val query: String, val date: LocalDate) : PlanCommand
    data class DeleteTask(val query: String, val date: LocalDate?) : PlanCommand
    data class AddAlarm(val label: String, val minute: Int, val daily: Boolean) : PlanCommand
    data object ListAlarms : PlanCommand
    data class CancelAlarm(val query: String) : PlanCommand
    data object Clarify : PlanCommand
    data object NotCommand : PlanCommand
}

/** Small deterministic command grammar. Unknown suspected planner instructions stay local. */
object PlanCommandParser {
    private val clock = Regex("\\b(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\b", RegexOption.IGNORE_CASE)
    private val date = Regex("\\b(today|tomorrow|\\d{4}-\\d{2}-\\d{2})\\b", RegexOption.IGNORE_CASE)
    private val suspected = Regex("\\b(?:task|activity|plan|alarm|reminder|schedule|cancel|complete|finish|delete)\\b", RegexOption.IGNORE_CASE)

    fun parse(text: String, today: LocalDate): PlanCommand {
        val input=text.trim().trimEnd('.', '!', '?').trim()
        val lower=input.lowercase(Locale.ROOT)
        if(lower in setOf("show my schedule","what is my schedule","list my tasks","show my tasks","what's on my schedule")) return PlanCommand.ListTasks
        if(lower in setOf("show my alarms","list my alarms","what alarms do i have")) return PlanCommand.ListAlarms
        val taskCommand = Regex("^(?:add|create)\\s+(?:a\\s+)?task\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)
        val scheduledCommand = Regex("^(?:schedule|plan)\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)
        val taskBody = taskCommand?.groupValues?.get(1) ?: scheduledCommand?.groupValues?.get(1)
        if(taskBody != null) {
            val range = Regex("\\bfrom\\s+\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?\\s+to\\s+\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?\\b",RegexOption.IGNORE_CASE)
            if(range.containsMatchIn(input)) return PlanCommand.Clarify
            val time=clock.findAll(input).firstOrNull {
                it.value.contains(":") || it.groupValues[3].isNotBlank() ||
                    it.value.trimStart().startsWith("at ",true) || it.value.trimStart().startsWith("from ",true)
            } ?: return PlanCommand.Clarify
            val dayMatch=date.find(input)
            val day=if(dayMatch == null) today else parseDate(dayMatch.value,today) ?: return PlanCommand.Clarify
            val title=taskBody.removePrefix("to ").removePrefix("To ")
                .replace(time.value," ")
                .replace(Regex("\\b(?:on|for)\\s+(?=today\\b|tomorrow\\b|\\d{4}-\\d{2}-\\d{2})",RegexOption.IGNORE_CASE)," ")
                .replace(Regex("\\b(today|tomorrow|\\d{4}-\\d{2}-\\d{2})\\b",RegexOption.IGNORE_CASE)," ")
                .replace(Regex("\\s+")," ").trim()
            return if(title.length in 2..120) PlanCommand.AddTask(title,day,timeMinute(time.groupValues[1],time.groupValues[2],time.groupValues[3]) ?: return PlanCommand.Clarify) else PlanCommand.Clarify
        }
        if(lower.startsWith("set alarm ") || lower.startsWith("add alarm ")) {
            val time=clock.find(input) ?: return PlanCommand.Clarify
            val label=input.substringAfter(' ').let { if(it.startsWith("alarm ",true)) it.drop(6) else it }
                .replace(time.value," ").replace(Regex("\\b(?:at|every day|daily)\\b",RegexOption.IGNORE_CASE)," ")
                .replace(Regex("\\s+")," ").trim()
            val minute=timeMinute(time.groupValues[1],time.groupValues[2],time.groupValues[3]) ?: return PlanCommand.Clarify
            return if(label.length in 2..120) PlanCommand.AddAlarm(label,minute,lower.contains("every day")||lower.contains("daily")) else PlanCommand.Clarify
        }
        Regex("^(?:complete|finish|mark) (?:task )?(.+)$",RegexOption.IGNORE_CASE).matchEntire(input)?.let {
            val requestedDate=date.find(input)?.value?.let { value -> parseDate(value,today) ?: return PlanCommand.Clarify } ?: today
            return PlanCommand.CompleteTask(it.groupValues[1].removePrefix("as done"),requestedDate)
        }
        Regex("^(?:delete|remove) (?:task|activity) (.+)$",RegexOption.IGNORE_CASE).matchEntire(input)?.let {
            val requestedDate = date.find(input)?.value?.let { value -> parseDate(value,today) ?: return PlanCommand.Clarify }
            val query = it.groupValues[1]
                .replace(Regex("\\b(today|tomorrow|\\d{4}-\\d{2}-\\d{2})\\b",RegexOption.IGNORE_CASE)," ")
                .replace(Regex("\\s+")," ").trim()
            return if(query.length in 2..120) PlanCommand.DeleteTask(query,requestedDate) else PlanCommand.Clarify
        }
        Regex("^(?:cancel|delete|remove) alarm (.+)$",RegexOption.IGNORE_CASE).matchEntire(input)?.let { return PlanCommand.CancelAlarm(it.groupValues[1]) }
        return if(suspected.containsMatchIn(lower)) PlanCommand.Clarify else PlanCommand.NotCommand
    }

    private fun parseDate(value:String,today:LocalDate):LocalDate? = when(value.lowercase(Locale.ROOT)) {
        "today" -> today
        "tomorrow" -> today.plusDays(1)
        else -> runCatching { LocalDate.parse(value,DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }
    private fun timeMinute(hourText:String,minuteText:String,period:String):Int? {
        val hour=hourText.toIntOrNull() ?: return null
        val minute=minuteText.ifBlank { "00" }.toIntOrNull() ?: return null
        if(minute !in 0..59) return null
        val h=when(period.lowercase(Locale.ROOT)) {
            "am" -> if(hour==12) 0 else hour.takeIf { it in 1..11 } ?: return null
            "pm" -> if(hour==12) 12 else hour.takeIf { it in 1..11 }?.plus(12) ?: return null
            else -> hour.takeIf { it in 0..23 } ?: return null
        }
        return h*60+minute
    }
}
