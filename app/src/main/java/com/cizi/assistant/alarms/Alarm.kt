package com.cizi.assistant.alarms

data class Alarm(val minute: Int, val label: String, var enabled: Boolean = true,
    val id: Long = 0, val repeatDays: Int = 127)
