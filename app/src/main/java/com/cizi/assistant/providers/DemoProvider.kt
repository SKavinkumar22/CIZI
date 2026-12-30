package com.cizi.assistant.providers

/** No remote client. Only explicit demo choices are supported. */
enum class Reply { INTRO, PLAN, GENERIC }
fun demoReply(input: String) = when (input.lowercase().trim()) {
    "hello", "hi" -> Reply.INTRO
    "plan", "today" -> Reply.PLAN
    else -> Reply.GENERIC
}