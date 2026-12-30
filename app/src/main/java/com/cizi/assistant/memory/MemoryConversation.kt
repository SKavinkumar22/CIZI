package com.cizi.assistant.memory

fun MemoryRepository.respond(intent: MemoryIntent): String = when (intent) {
    MemoryIntent.Clarify -> "Which memory should I use? For example, say “Remember that my preferred programming language is Python.”"
    MemoryIntent.ListAll -> list(limit = 8).let { memories ->
        if (memories.isEmpty()) "I don’t have any saved memories yet."
        else memories.joinToString("\n") { "${it.subject}: ${it.value}" } + "\nOpen Memory to browse your saved items."
    }
    is MemoryIntent.Find -> {
        find(intent.subject)?.let { "Your ${it.subject} is ${it.value}." }
            ?: "I don’t have that saved. Would you like me to remember it?"
    }
    is MemoryIntent.Forget -> {
        val subject = MemoryPolicy.key(intent.subject)
        if (subject in setOf("all", "everything", "all memories", "my memories")) {
            "To clear all memories, open Memory and confirm Clear all."
        } else if (subject in setOf("it", "this", "that", "them")) {
            "Which saved memory should I forget?"
        } else {
            val memory = find(subject)
            if (memory != null && delete(memory.id)) "I deleted your ${memory.subject}."
            else "I couldn’t find that memory to delete."
        }
    }
    is MemoryIntent.Save -> {
        MemoryPolicy.validate(intent.subject, intent.value)
        val key = MemoryPolicy.key(intent.subject)
        val old = find(key)
        when {
            intent.update && old == null -> "I don’t have that memory yet. Say “Remember” to create it."
            old?.value == intent.value.trim() -> "I already have that saved."
            old != null && !intent.update -> "There’s already a memory for $key. Say “Update my $key to…” to replace it."
            save(key, intent.value, old?.category ?: MemoryPolicy.category(key), "conversation", old?.id) ->
                if (intent.update) "I updated your $key." else "I saved your $key."
            else -> "The memory changed before I could save it. Please try again."
        }
    }
}
