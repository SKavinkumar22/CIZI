package com.cizi.assistant.alerts

/** Selects at most the latest occurrence missed during a short reboot window. */
internal object MissedAlertRecovery {
    const val MAX_LATENESS_MILLIS = 30L * 60L * 1000L

    fun latestRecent(dueTimes: List<Long>, now: Long, maxLateness: Long = MAX_LATENESS_MILLIS): Long? {
        require(maxLateness > 0)
        return dueTimes.asSequence().filter { it > 0 && it <= now && now - it <= maxLateness }.maxOrNull()
    }
}