package com.cizi.assistant.ui

import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.cizi.assistant.R
import com.cizi.assistant.domain.Screen
import com.cizi.assistant.memory.Category
import com.cizi.assistant.memory.Memory

private fun Category.displayName() = name.lowercase().replaceFirstChar { it.titlecase() }

fun MainActivity.memoryScreen() {
    label(page, s(R.string.memory_privacy), 15, sub, gap = 8)
    val query = field(page, R.string.memory_search)
    var category: Category? = null
    var generation = 0
    val categories = arrayOf(s(R.string.memory_all), *Category.entries.map { it.displayName() }.toTypedArray())
    val controls = row(gap = 8)
    val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    fun refresh() {
        val request = ++generation
        val selected = category
        val search = query.text.toString()
        model.withMemory({ count() to list(selected, search) }) { outcome ->
            if (isDestroyed || state.screen != Screen.MEMORY || !results.isAttachedToWindow || request != generation)
                return@withMemory
            results.removeAllViews()
            outcome.onSuccess { (count, memories) ->
                label(results, s(R.string.memory_count, count), 16, ink, true, 8)
                if (memories.isEmpty()) label(results, s(R.string.memory_empty), 15, sub, gap = 8)
                if (memories.size == 40) label(results, s(R.string.memory_limit), 14, sub, gap = 8)
                for (memory in memories) {
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        background = glass(violet)
                    }
                    put(results, card, gap = 12)
                    label(card, memory.category.displayName(), 13, sub)
                    label(card, memory.subject, 18, ink, true, 4)
                    label(card, memory.value, 16, ink, gap = 4)
                    val buttons = row(card, 8)
                    icon(buttons, R.drawable.ic_pencil, R.string.memory_edit) { memoryEditor(memory, ::refresh) }
                    icon(buttons, R.drawable.ic_trash, R.string.memory_delete) {
                        dialog().setTitle(R.string.memory_delete_confirm)
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.clear) { _, _ ->
                                model.withMemory({ delete(memory.id) }) {
                                    if (!isDestroyed) {
                                        if (it.getOrDefault(false)) removeLocalMemoryTurns()
                                        else memoryNotice(R.string.memory_error)
                                        refresh()
                                    }
                                }
                            }.show()
                    }
                }
            }.onFailure { label(results, s(R.string.memory_error), 15, amber, gap = 8) }
        }
    }
    lateinit var filter: android.widget.TextView
    filter = action(controls, R.string.memory_filter, gap = 0) {
        choose(R.string.memory_filter, categories, category?.ordinal?.plus(1) ?: 0) {
            category = Category.entries.getOrNull(it - 1)
            filter.text = categories[it]
            refresh()
        }
    }
    action(controls, R.string.memory_add, true, 4) { memoryEditor(null, ::refresh) }
    action(page, R.string.memory_clear) {
        dialog().setTitle(R.string.memory_clear_confirm).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clear) { _, _ ->
                model.withMemory({ clear() }) {
                    if (!isDestroyed) {
                        if (it.isSuccess) removeLocalMemoryTurns() else memoryNotice(R.string.memory_error)
                        refresh()
                    }
                }
            }.show()
    }
    put(page, results)
    val refreshSearch = Runnable { refresh() }
    query.doAfterTextChanged {
        generation++
        query.removeCallbacks(refreshSearch)
        query.postDelayed(refreshSearch, 250)
    }
    query.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: android.view.View) = Unit
        override fun onViewDetachedFromWindow(view: android.view.View) {
            query.removeCallbacks(refreshSearch)
        }
    })
    results.post { refresh() }
}

private fun MainActivity.removeLocalMemoryTurns() {
    if (!state.localMemoryPending) state.messages.removeAll { it.localMemory }
}

private fun MainActivity.memoryNotice(id: Int) {
    android.widget.Toast.makeText(this, id, android.widget.Toast.LENGTH_SHORT).show()
}

private fun MainActivity.memoryEditor(memory: Memory?, refresh: () -> Unit) {
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(8))
    }
    val subject = field(form, R.string.memory_subject).apply { setText(memory?.subject.orEmpty()) }
    val value = field(form, R.string.memory_value).apply {
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        maxLines = 3
        filters = arrayOf(android.text.InputFilter.LengthFilter(300))
        setText(memory?.value.orEmpty())
    }
    val names = Category.entries.map { it.displayName() }.toTypedArray()
    val categories = android.widget.Spinner(this).apply {
        adapter = android.widget.ArrayAdapter(this@memoryEditor, android.R.layout.simple_spinner_dropdown_item, names)
        minimumHeight = dp(48)
        contentDescription = s(R.string.memory_filter)
        setSelection(memory?.category?.ordinal ?: Category.GENERAL.ordinal)
    }
    put(form, categories)
    val editor = dialog().setTitle(if (memory == null) R.string.memory_add else R.string.memory_edit)
        .setView(form).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, null).create()
    editor.setOnShowListener {
        val save = editor.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        save.setOnClickListener {
            val key = subject.text.toString()
            val text = value.text.toString()
            val category = Category.entries[categories.selectedItemPosition]
            val cancel = editor.getButton(android.content.DialogInterface.BUTTON_NEGATIVE)
            save.isEnabled = false
            cancel.isEnabled = false
            editor.setCancelable(false)
            model.withMemory({ save(key, text, category, "manual", memory?.id) }) { result ->
                if (isDestroyed) return@withMemory
                save.isEnabled = true
                cancel.isEnabled = true
                editor.setCancelable(true)
                when {
                    result.getOrDefault(false) -> {
                        editor.dismiss()
                        removeLocalMemoryTurns()
                        refresh()
                    }
                    result.isSuccess -> subject.error = s(R.string.memory_duplicate)
                    result.exceptionOrNull() is IllegalArgumentException -> value.error = s(R.string.memory_invalid)
                    else -> memoryNotice(R.string.memory_error)
                }
            }
        }
    }
    editor.show()
}
