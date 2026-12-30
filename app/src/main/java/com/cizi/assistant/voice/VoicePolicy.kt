package com.cizi.assistant.voice

enum class RecognitionLanguage(val tag: String, val label: String) {
    INDIAN_ENGLISH("en-IN", "English (India)"),
    TAMIL("ta-IN", "Tamil (India)"),
    TANGLISH("en-IN", "Tanglish (best effort)")
}

enum class RecognitionRoute { ON_DEVICE, SYSTEM, BLOCKED, UNAVAILABLE }

enum class MicAccess { BLOCKED, REQUEST_PERMISSION, READY }

object VoicePolicy {
    data class OutputVoice(val name: String, val language: String, val country: String)

    fun outputLanguage(text: String) = if (text.any { it in '\u0B80'..'\u0BFF' }) "ta" else "en"

    fun selectOutputVoice(
        language: String, preferred: String, legacy: String, available: List<OutputVoice>
    ): OutputVoice? {
        val matching = available.filter { it.language == language }
        return matching.firstOrNull { it.name == preferred }
            ?: matching.firstOrNull { it.name == legacy }
            ?: matching.firstOrNull { it.country == "IN" }
            ?: matching.firstOrNull()
    }

    fun micAccess(route: RecognitionRoute, granted: Boolean) = when {
        route == RecognitionRoute.BLOCKED || route == RecognitionRoute.UNAVAILABLE -> MicAccess.BLOCKED
        !granted -> MicAccess.REQUEST_PERMISSION
        else -> MicAccess.READY
    }

    fun offlineOutput(initialized: Boolean, requiresNetwork: Boolean, missingPackage: Boolean) =
        initialized && !requiresNetwork && !missingPackage

    fun recognition(onDevice: Boolean, system: Boolean, online: Boolean, consent: Boolean) = when {
        onDevice -> RecognitionRoute.ON_DEVICE
        !system -> RecognitionRoute.UNAVAILABLE
        online && consent -> RecognitionRoute.SYSTEM
        else -> RecognitionRoute.BLOCKED
    }

    fun transcript(text: String?, limit: Int) =
        text.orEmpty().trim().take(limit).let {
            if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it
        }

    fun pronunciation(text: String, name: String, spoken: String): String {
        if (name.isBlank() || spoken.isBlank()) return text
        return Regex("(?<![\\p{L}\\p{M}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{M}\\p{N}])",
            RegexOption.IGNORE_CASE).replace(text) { spoken }
    }
    fun brandPronunciation(text: String, language: String): String =
        Regex("(?<![\\p{L}\\p{M}\\p{N}])CIZI(?![\\p{L}\\p{M}\\p{N}])", RegexOption.IGNORE_CASE)
            .replace(text, if (language == "ta") "சிஸி" else "See-Zee")
}

internal class VoiceSession {
    enum class Work { NONE, RECOGNITION, PLAYBACK }
    var work = Work.NONE
        private set
    var generation = 0L
        private set

    fun start(next: Work): Long {
        require(next != Work.NONE && work == Work.NONE)
        work = next
        return ++generation
    }

    fun accepts(id: Long, expected: Work) = id == generation && work == expected

    fun end() {
        generation++
        work = Work.NONE
    }
}
