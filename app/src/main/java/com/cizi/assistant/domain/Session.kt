package com.cizi.assistant.domain

import com.cizi.assistant.alarms.Alarm
import com.cizi.assistant.voice.Phase
import com.cizi.assistant.notifications.Decision
import java.time.LocalDate

enum class Screen { HOME, PLANNER, INSIGHTS, ALARMS, SETTINGS, CHAT, MAIL, MEMORY, TRAVEL, ANALYTICS, WEATHER }
enum class Rank { HIGH, NORMAL, LOW }
data class Task(val title: String, val minute: Int, val rank: Rank, var done: Boolean = false,
    val id: Long = 0, val startDate: LocalDate? = null, val repeatDays: Int = 0,
    val remindBefore: Int = 0)
data class Message(val text: String, val mine: Boolean, val sent: java.time.LocalTime = java.time.LocalTime.now(), val fromGemini: Boolean = false, val localMemory: Boolean = false)
enum class Greeting { MORNING, AFTERNOON, EVENING }

class Session(val today: LocalDate = LocalDate.now()) {
    var day = today
    var screen = Screen.HOME
        private set
    private val history = mutableListOf<Screen>()
    val tasks = mutableMapOf<LocalDate, MutableList<Task>>()
    private val recurringTasks = mutableListOf<Task>()
    private val recurringDone = mutableSetOf<Pair<Long, LocalDate>>()
    val alarms = mutableListOf<Alarm>()
    val decisions = mutableMapOf<Int, Decision>()
    val messages = mutableListOf<Message>()
    var phase = Phase.IDLE
    var draft = ""
    var waiting = false
    var requestActive = false
        private set
    var error = false
    var errorText = ""
    var pendingReply = ""
    fun open(next: Screen) {
        if (screen == next) return
        if (next.ordinal < 5) {
            history.clear()
            if (next != Screen.HOME) history.add(Screen.HOME)
        } else history.add(screen)
        screen = next
    }
    fun back(): Boolean {
        screen = history.removeLastOrNull() ?: return false
        return true
    }
    fun scheduleAt(date: LocalDate): List<Task> = (tasks[date].orEmpty() + recurringTasks
        .filter { it.startDate != null && !date.isBefore(it.startDate) &&
            (it.repeatDays and (1 shl (date.dayOfWeek.value - 1))) != 0 }
        .map { it.copy(done = (it.id to date) in recurringDone) }).sortedBy { it.minute }
    fun schedule() = scheduleAt(day)
    fun installPlan(items: List<Task>, completed: Set<Pair<Long, LocalDate>>, savedAlarms: List<Alarm>) {
        tasks.clear(); recurringTasks.clear(); recurringDone.clear(); alarms.clear()
        items.forEach(::putPlannedTask)
        recurringDone.addAll(completed)
        alarms.addAll(savedAlarms)
    }
    fun putPlannedTask(task: Task) {
        require(task.id > 0 && task.startDate != null)
        tasks.values.forEach { list -> list.removeAll { it.id == task.id } }
        recurringTasks.removeAll { it.id == task.id }
        if (task.repeatDays == 0) tasks.getOrPut(task.startDate) { mutableListOf() }.add(task)
        else recurringTasks.add(task)
    }
    fun removePlannedTask(id: Long) {
        if (id <= 0) return
        tasks.values.forEach { it.removeAll { item -> item.id == id } }
        recurringTasks.removeAll { it.id == id }
        recurringDone.removeAll { it.first == id }
    }
    fun markPlannedDone(task: Task, date: LocalDate, done: Boolean) {
        if (task.repeatDays == 0) tasks[date]?.firstOrNull { it.id == task.id }?.done = done
        else if (done) recurringDone.add(task.id to date) else recurringDone.remove(task.id to date)
    }
    fun allPlannedTasks(): List<Task> = tasks.values.flatten() + recurringTasks
    fun add(title: String, minute: Int, rank: Rank): Boolean {
        if (title.isBlank() || minute !in 0..1439 || schedule().any { it.minute == minute }) return false
        tasks.getOrPut(day) { mutableListOf() }.add(Task(title.trim(), minute, rank))
        return true
    }
    var period = 0
    fun periodData(date: LocalDate): Map<LocalDate,List<Task>> {
        val start = when(period) { 1 -> date.minusDays(date.dayOfWeek.value-1L)
            2 -> date.withDayOfMonth(1); else -> date }
        val days = when(period) { 1 -> 7; 2 -> date.lengthOfMonth(); else -> 1 }
        return (0 until days).map { start.plusDays(it.toLong()) }.mapNotNull {
            val entries = scheduleAt(it)
            if(entries.isEmpty()) null else it to entries
        }.toMap()
    }
    fun overdue(date:LocalDate, minute:Int) = scheduleAt(date).count { !it.done && it.minute < minute }
    fun edit(task:Task,title:String,minute:Int,rank:Rank):Boolean {
        val list=tasks[day] ?: return false
        val index=list.indexOfFirst { it===task }
        if(index<0 || title.isBlank() || minute !in 0..1439 || list.any { it!==task && it.minute==minute }) return false
        list[index]=task.copy(title=title.trim(),minute=minute,rank=rank)
        return true
    }
    fun decide(index: Int, choice: Decision): Boolean {
        if (index !in 0..1 || index in decisions) return false
        decisions[index] = choice
        return true
    }
    fun saveAlarm(index: Int?, minute: Int, label: String): Boolean {
        if (minute !in 0..1439 || alarms.indices.any { it != index && alarms[it].minute == minute }) return false
        if (index == null) alarms.add(Alarm(minute, label))
        else if (index in alarms.indices) alarms[index] = alarms[index].copy(minute = minute, label = label)
        else return false
        return true
    }
    var localMemoryPending = false
        private set

    fun submit(input: String, localMemory: Boolean = false): Boolean {
        if (input.isBlank() || waiting) return false
        messages.add(Message(input.trim(), true, localMemory = localMemory))
        localMemoryPending = localMemory
        waiting = true
        requestActive = false
        draft = ""
        return true
    }
    /** Claims one pending user turn for dispatch; also supports retry after finish(null). */
    fun beginRequest(): Boolean {
        if (localMemoryPending || requestActive || messages.lastOrNull()?.mine != true) return false
        waiting = true
        error = false
        errorText = ""
        requestActive = true
        return true
    }
    fun finish(reply: String?, fromGemini: Boolean = false) {
        if (!waiting) return
        error = reply == null
        requestActive = false
        if (reply != null) errorText = ""
        if (reply != null) messages.add(Message(reply, false, fromGemini = fromGemini, localMemory = localMemoryPending))
        waiting = false
        localMemoryPending = false
        if (messages.size > 60) messages.subList(0, messages.size - 60).clear()
    }
    fun geminiMessages(): List<Message> = messages.filter { !it.localMemory && (it.mine || it.fromGemini) }

    fun previewReply(reply: String) {
        if (!waiting && messages.isEmpty()) messages.add(Message(reply, false))
    }

    var onlineConversation = false
        private set

    fun selectConversationMode(online: Boolean, informedConsent: Boolean = false): Boolean {
        if (waiting || (online && !informedConsent)) return false
        clearConversation()
        onlineConversation = online
        return true
    }

    fun dispatchOnline(credentialConsent: Boolean, dispatch: () -> Boolean): Boolean =
        onlineConversation && credentialConsent && dispatch()

    fun clearConversation() {
        onlineConversation = false
        messages.clear()
        localMemoryPending = false
        waiting = false
        requestActive = false
        error = false
        errorText = ""
        draft = ""
    }
    companion object {
        fun greeting(hour: Int) = when (hour) {
            in 0..11 -> Greeting.MORNING
            in 12..16 -> Greeting.AFTERNOON
            else -> Greeting.EVENING
        }
    }
}
