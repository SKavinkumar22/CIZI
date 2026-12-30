package com.cizi.assistant.storage

import android.content.Context
import com.cizi.assistant.security.Policy

class Preferences(private val file:android.content.SharedPreferences) {
    constructor(context:Context):this(context.getSharedPreferences("appearance", Context.MODE_PRIVATE))
    var name: String
        get() = file.getString("name", "").orEmpty()
        set(value) { file.edit().putString("name", Policy.name(value)).apply() }
    var onboarded: Boolean
        get() = file.getBoolean("ready", false)
        set(value) { file.edit().putBoolean("ready", value).apply() }
    var reduced: Boolean
        get() = file.getBoolean("reduce", false)
        set(value) { file.edit().putBoolean("reduce", value).apply() }
    fun option(key: String) = file.getInt(key, 0)
    fun select(key: String, index: Int) = file.edit().putInt(key, index).apply()
    fun clear() = file.edit().clear().apply()
}