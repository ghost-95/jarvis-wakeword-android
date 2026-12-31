package com.jarvis.wakeword

/** Reading project-note sentences. Plain Kotlin, so it can be tested. */
object Notes {

    private const val PREFIX = "Project "

    private val ADD = Regex(
        "^(?:please )?(?:add )?note (?:for|to) project ([^:,]{1,40})\\s*[:,]\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val KIND = Regex(
        "^(?:please )?project ([^:,]{1,40}?) (goal|decision|deadline|problem|file|depends on)\\s*:\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    /** Project name and note. A goal, deadline and so on keeps its label inside the note. */
    fun add(message: String): Pair<String, String>? {
        ADD.find(message.trim())?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        val found = KIND.find(message.trim()) ?: return null
        return found.groupValues[1].trim() to "${found.groupValues[2].lowercase()}: ${found.groupValues[3].trim()}"
    }

    fun show(message: String): String? = Regex(
        "^(?:please )?(?:show|open|list)(?: me)?(?: the)?(?: notes (?:for|of))? project ([^:]{1,40}?)(?: notes)?$",
        RegexOption.IGNORE_CASE
    ).find(message.trim().trimEnd('.', '!', '?'))?.groupValues?.get(1)?.trim()

    fun wantsList(message: String) = Regex("^(?:show |list )?(?:my )?projects$", RegexOption.IGNORE_CASE)
        .matches(message.trim().trimEnd('.', '!', '?'))

    fun line(project: String, note: String) = "$PREFIX$project: $note"

    fun of(project: String, memories: List<String>): List<String> {
        val start = "$PREFIX$project: "
        return memories.filter { it.startsWith(start, ignoreCase = true) }.map { it.substring(start.length) }
    }

    fun projects(memories: List<String>): List<String> = memories
        .filter { it.startsWith(PREFIX) && ": " in it }
        .map { it.substring(PREFIX.length).substringBefore(": ") }
        .distinctBy { it.lowercase() }
}
