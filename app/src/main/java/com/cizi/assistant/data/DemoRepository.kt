package com.cizi.assistant.data

import com.cizi.assistant.domain.*

object DemoRepository {
    fun seed(names: List<String>): Session = Session().apply {
        add(names[0], 540, Rank.HIGH)
        add(names[1], 810, Rank.NORMAL)
        add(names[2], 1050, Rank.LOW)
        day = today.plusDays(1)
        add(names[3], 600, Rank.NORMAL)
        day = today
        saveAlarm(null, 390, names[4])
        saveAlarm(null, 1020, names[5])
        alarms.last().enabled = false
    }
}