package com.cizi.assistant.domain

import java.time.LocalDate
import java.time.LocalDateTime

fun Task.overdueAt(day:LocalDate,now:LocalDateTime):Boolean =
    !done && (day<now.toLocalDate() || (day==now.toLocalDate() && minute<now.hour*60+now.minute))