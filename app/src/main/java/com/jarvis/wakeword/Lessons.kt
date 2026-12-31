package com.jarvis.wakeword

/** Things you teach the agents in your own words. Plain Kotlin, so it can be tested. */
object Lessons {

    const val LIMIT = 30

    data class Lesson(val agent: String, val text: String)

    private val AGENTS = listOf(
        "core", "memory", "scout", "chronos", "device", "sentinel", "brief", "music", "locate", "business", "creator"
    )

    private val TEACH = Regex(
        "^(?:(?:hey |ok )?jarvis[, ]+)?(?:please )?teach (?:the )?(everyone|all agents|all|${AGENTS.joinToString("|")})" +
            "(?: agent)? (?:that |to )?(.{4,200})$", RegexOption.IGNORE_CASE
    )

    /** Null when the message is not a lesson. An empty agent means every agent. */
    fun parse(message: String): Lesson? {
        val found = TEACH.find(message.trim()) ?: return null
        val who = found.groupValues[1].lowercase()
        return Lesson(if (who in AGENTS) who.uppercase() else "", found.groupValues[2].trim().replace('\n', ' '))
    }

    fun write(all: List<Lesson>) = all.takeLast(LIMIT).joinToString("\n") { "${it.agent}\t${it.text.replace('\t', ' ')}" }

    fun read(text: String) = text.split("\n").mapNotNull {
        val tab = it.indexOf('\t')
        if (tab < 0) null else Lesson(it.substring(0, tab), it.substring(tab + 1))
    }

    /** What one agent is told: its own lessons and the shared ones. */
    fun forAgent(all: List<Lesson>, agent: String): String {
        val mine = all.filter { it.agent.isEmpty() || it.agent == agent }
        return if (mine.isEmpty()) "" else "\nThe user taught you these preferences. Follow them unless they " +
            "conflict with the rules above:\n" + mine.joinToString("\n") { "- ${it.text}" }
    }

    fun list(all: List<Lesson>) = all.mapIndexed { i, it ->
        "${i + 1}. ${it.agent.ifEmpty { "Everyone" }}: ${it.text}"
    }.joinToString("\n").ifEmpty { "Nothing taught yet. Say: teach everyone to answer in short sentences." }
}
