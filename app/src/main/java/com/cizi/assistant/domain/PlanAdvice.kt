package com.cizi.assistant.domain

/** Deterministic, on-device suggestions based only on the visible saved plan. */
sealed interface PlanAdvice {
    data class UpcomingPriority(val task: Task) : PlanAdvice
    data class CloseActivities(val first: Task, val second: Task) : PlanAdvice
    data class EarlyTomorrow(val task: Task) : PlanAdvice

    companion object {
        fun from(today: List<Task>, tomorrow: List<Task>, nowMinute: Int): List<PlanAdvice> {
            val active = today.filter { !it.done }.sortedBy { it.minute }
            val result = mutableListOf<PlanAdvice>()
            active.firstOrNull { it.rank == Rank.HIGH && it.minute in nowMinute..(nowMinute + 120) }
                ?.let { result.add(UpcomingPriority(it)) }
            active.zipWithNext().firstOrNull { (a,b) -> b.minute-a.minute in 0..30 }
                ?.let { (a,b) -> result.add(CloseActivities(a,b)) }
            tomorrow.filter { !it.done && it.minute < 600 }.minByOrNull { it.minute }
                ?.let { result.add(EarlyTomorrow(it)) }
            return result
        }
    }
}
