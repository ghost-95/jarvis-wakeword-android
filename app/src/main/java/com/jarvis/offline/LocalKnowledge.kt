package com.jarvis.offline

class LocalKnowledge(private val lookup: (String) -> String?) {
    fun answer(query: String): String? = lookup(query.trim().lowercase())
    fun handle(command: String): String? = when {
        command.startsWith("time") -> "Local time is available from the device clock."
        command.startsWith("open") -> "Supported phone operation: open app."
        else -> null
    }
}
