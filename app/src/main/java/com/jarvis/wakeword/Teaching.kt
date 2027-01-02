package com.jarvis.wakeword

import android.content.Context

/** Keeps the lessons on the phone and tells each agent who it is. */
object Teaching {

    private fun all(context: Context) = Lessons.read(Brain.prefs(context).getString("lessons", "").orEmpty())

    private fun save(context: Context, all: List<Lessons.Lesson>) =
        Brain.prefs(context).edit().putString("lessons", Lessons.write(all)).apply()

    fun handle(context: Context, message: String): String? {
        val text = message.trim().trimEnd('.', '!', '?')
        Lessons.parse(text)?.let {
            save(context, all(context) + it)
            return "Learned. ${it.agent.ifEmpty { "Every agent" }} will follow that from now on."
        }
        if (text.lowercase() in listOf("show lessons", "my lessons", "what have i taught you")) {
            return Lessons.list(all(context))
        }
        Regex("^(?:forget|remove|delete) lesson (\\d+)$", RegexOption.IGNORE_CASE).find(text)?.let {
            val at = (it.groupValues[1].toIntOrNull() ?: 0) - 1
            val lessons = all(context)
            if (at !in lessons.indices) return "There is no lesson ${at + 1}. Say: show lessons."
            save(context, lessons.filterIndexed { i, _ -> i != at })
            return "Forgotten."
        }
        return null
    }

    /** Extra instructions for the agent that is answering. */
    fun brief(context: Context, agent: Agent): String {
        val skills = SkillFactory.installed(context).joinToString("; ") {
            "say \"${it.optString("trigger")}\" for ${it.optString("description")}"
        }
        return "\nYou are answering as the ${Crew.shown(agent.name)} agent. Answer only what was asked, in your own area, " +
            "without speaking for the other agents." +
            (if (skills.isEmpty()) "" else "\nSkills all agents share: $skills") +
            Lessons.forAgent(all(context), agent.name)
    }
}
