package com.cizi.assistant.voice

import android.content.Context

class VoicePreferences(context: Context) {
    private val store = context.getSharedPreferences("voice_audio", Context.MODE_PRIVATE)
    var language: RecognitionLanguage
        get() = RecognitionLanguage.entries.getOrNull(store.getInt("language", 0)) ?: RecognitionLanguage.INDIAN_ENGLISH
        set(value) { store.edit().putInt("language", value.ordinal).apply() }
    var voice: String
        get() = store.getString("voice", "").orEmpty()
        set(value) { store.edit().putString("voice", value).apply() }
    var englishVoice: String
        get() = store.getString("english_voice", "").orEmpty()
        set(value) { store.edit().putString("english_voice", value).apply() }
    var tamilVoice: String
        get() = store.getString("tamil_voice", "").orEmpty()
        set(value) { store.edit().putString("tamil_voice", value).apply() }
    fun preferredVoice(language: String) = if (language == "ta") tamilVoice else englishVoice
    var rate: Float
        get() = store.getFloat("rate", 1.0f).coerceIn(.75f, 1.25f)
        set(value) { store.edit().putFloat("rate", value.coerceIn(.75f, 1.25f)).apply() }
    var pitch: Float
        get() = store.getFloat("pitch", 1f).coerceIn(.8f, 1.2f)
        set(value) { store.edit().putFloat("pitch", value.coerceIn(.8f, 1.2f)).apply() }
    var volume: Float
        get() = store.getFloat("volume", 1f).coerceIn(0f, 1f)
        set(value) { store.edit().putFloat("volume", value.coerceIn(0f, 1f)).apply() }
    var pronunciation: String
        get() = store.getString("pronunciation", "").orEmpty()
        set(value) { store.edit().putString("pronunciation", value.trim().take(80)).apply() }
    var automatic: Boolean
        get() = store.getBoolean("automatic", false)
        set(value) { store.edit().putBoolean("automatic", value).apply() }
}
