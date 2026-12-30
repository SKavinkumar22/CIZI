package com.cizi.assistant.memory

import java.util.Locale

enum class Category { PROFILE, PREFERENCE, ROUTINE, GOAL, PROJECT, GENERAL }

data class Memory(val id: Long, val category: Category, val subject: String, val value: String,
                  val created: Long, val updated: Long, val source: String)

object MemoryPolicy {
    private val secret = Regex(
        """Bearer\s+\S+|AIza[0-9A-Za-z_-]{20,}|(?:gh[pousr]_|github_pat_|xox[baprs]-|sk-|ya29\.|1//)[A-Za-z0-9._/-]{8,}|eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+|password|passphrase|passcode|api[\s_-]*key|token|secret|credential|private key|\b(?:otp|pin|cvv|ssn|aadhaar|passport|bank|salary|card number|account number|routing number|credit card|debit card|iban|upi pin|private key|medical|diagnosis|address|phone)\b|@|(?:\d[ -]?){7}|[a-z0-9_-]{24,}""",
        RegexOption.IGNORE_CASE
    )
    fun key(subject: String): String {
        val normalized = subject.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ")
            .trim().removePrefix("my ").replace("favourite", "favorite")
        return when (normalized) {
            "programming preference", "preferred programming language" -> "preferred programming language"
            "gym timing", "gym schedule" -> "gym time"
            else -> normalized
        }
    }

    fun hasSensitiveText(text: String): Boolean = secret.containsMatchIn(text)

    fun validate(subject: String, value: String) {
        require(key(subject).length in 2..80 && subject.length <= 80)
        require(key(subject) !in setOf("it", "this", "that", "all", "everything", "something", "them"))
        require(value.trim().length in 1..300)
        require(!secret.containsMatchIn(subject) && !secret.containsMatchIn(value))
        require((subject + value).none { it.isISOControl() })
    }

    fun category(subject: String): Category = when {
        Regex("prefer|favorite").containsMatchIn(subject) -> Category.PREFERENCE
        Regex("routine|time|schedule").containsMatchIn(subject) -> Category.ROUTINE
        "goal" in subject -> Category.GOAL
        "project" in subject -> Category.PROJECT
        subject in setOf("name", "occupation", "language") -> Category.PROFILE
        else -> Category.GENERAL
    }
}

sealed interface MemoryIntent {
    data class Save(val subject: String, val value: String, val update: Boolean) : MemoryIntent
    data class Find(val subject: String) : MemoryIntent
    data class Forget(val subject: String) : MemoryIntent
    data object ListAll : MemoryIntent
    data object Clarify : MemoryIntent

    companion object {
        // Anchor to a directive so questions about memory, storage or history stay in chat.
        private val suspected = Regex(
            """^(?:please\s+)?(?:remember\b|forget\b|(?:don['’]t|do not) forget\b|(?:save|store)\s+(?:this|that|it|these|the|my)\b|keep\s+.+\s+in memory\b|make a note\b|(?:update|change)\s+(?:my|what you remember)\b|what do you remember\b|(?:nyaa?bagam|gnabagam)\s+(?:vechuko|vachuko)\b|idha\s+(?:save panniko|marandhudu)\b|(?:இதை\s+)?(?:நினைவில்\s+வைத்துக்கொள்|மறந்துவிடு))"""
        )

        fun parse(text: String): MemoryIntent? {
            val input = text.trim().trimEnd('.', '?', '!').trim()
            val lower = input.lowercase(Locale.ROOT)
            if (lower in setOf("what do you remember about me", "list my memories")) return ListAll
            Regex("^remember (?:that )?(?:my )?(.+?)\\s+is\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(input)?.let { return Save(it.groupValues[1], it.groupValues[2], false) }
            Regex("^(?:change|update) (?:my )?(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(input)?.let { return Save(it.groupValues[1], it.groupValues[2], true) }
            Regex("^forget (?:my )?(.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(input)?.let {
                    val subject = it.groupValues[1]
                    if (MemoryPolicy.key(subject) in setOf("this information", "that information", "this", "that", "it"))
                        return Clarify
                    return Forget(subject)
                }
            Regex("^(?:what is my|do you remember my) (.+)$", RegexOption.IGNORE_CASE)
                .matchEntire(input)?.let { return Find(it.groupValues[1]) }
            return if (suspected.containsMatchIn(lower)) Clarify else null
        }
    }
}
