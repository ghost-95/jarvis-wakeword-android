package com.jarvis.wakeword

/** The seven agents you see. Older ability names stay inside the code and answer as one of these. */
object Crew {

    const val SELF = "JARVIS"

    val ROLES = linkedMapOf(
        "FRIDAY" to "voice, conversation, translation, replies and music",
        "XAVIER" to "research, web search and learning",
        "ROCKET" to "coding, automation and repair",
        "FURY" to "missions, planning, approvals and security",
        "KAREN" to "reminders, scheduling, phone control and location",
        "STRANGE" to "money, markets, portfolio and business",
        "VISION" to "camera, images, files, memory and creative work"
    )

    private val OWNER = mapOf(
        "LINGUA" to "FRIDAY", "COACH" to "FRIDAY", "MUSIC" to "FRIDAY",
        "SCOUT" to "XAVIER", "TUTOR" to "XAVIER",
        "CODER" to "ROCKET",
        "PLANNER" to "FURY", "SENTINEL" to "FURY",
        "CHRONOS" to "KAREN", "DEVICE" to "KAREN", "LOCATE" to "KAREN", "BRIEF" to "KAREN",
        "BUSINESS" to "STRANGE",
        "FILES" to "VISION", "MEMORY" to "VISION", "CREATOR" to "VISION"
    )

    /** The name to show for an ability; "CORE" is JARVIS itself. */
    fun shown(ability: String) = OWNER[ability] ?: if (ability == "CORE") SELF else ability

    private val ADDRESSED = Regex(
        "^(?:(?:hey |ok |ask )(friday|xavier|rocket|fury|karen|strange)\\b|(friday|xavier|rocket|fury|karen|strange)(?: agent\\b|[,:]))[,:]?\\s*(.+)",
        RegexOption.IGNORE_CASE
    )

    /** "ask Fury to check my phone" gives ("FURY", "check my phone"). */
    fun called(message: String): Pair<String, String>? {
        val found = ADDRESSED.find(message.trim()) ?: return null
        val name = found.groupValues[1].ifEmpty { found.groupValues[2] }.uppercase()
        val rest = found.groupValues[3].removePrefix("to ")
        return name to if (name == "XAVIER" && !rest.startsWith("search")) "research $rest" else rest
    }

    /** Questions about the team are answered from this list, never guessed by an AI. */
    fun about(message: String): String? {
        val text = message.lowercase().trim().trimEnd('.', '!', '?')
        val asked = Regex("\\b(how ?many|which|list|introduce|show|name|what are|who are)\\b.*\\bagents?\\b").containsMatchIn(text) &&
            !Regex("\\b(doing|working|status|integrate|add)\\b").containsMatchIn(text)
        val one = Regex("^(?:who is|what about|what does|do you have|introduce) (friday|xavier|rocket|fury|karen|strange|vision)(?: do)?$")
            .find(text)?.groupValues?.get(1)?.uppercase()
        return when {
            one != null -> "$one is one of my seven agents and handles ${ROLES.getValue(one)}."
            asked -> "I have seven agents:\n" + ROLES.entries.joinToString("\n") { "• ${it.key}: ${it.value}" }
            else -> null
        }
    }

    fun roster() = "\nYour team is exactly these seven agents, all connected to you: " +
        ROLES.entries.joinToString("; ") { "${it.key} (${it.value})" } + "."

    /** How ROCKET writes code: the working method, sent with every coding request. */
    const val CODE_STYLE = """
Write code with this method:
1. Restate the goal in one line and name any assumption. Ask only if a wrong guess would waste real work.
2. Read the existing code first. Reuse what is there and match its naming, layout and language.
3. Make the smallest change that fully solves the problem. No unused code, no placeholders.
4. Keep pure logic apart from phone or network code, so the logic can be tested.
5. Handle failures: say what went wrong in plain words and never hide an error.
6. Never put keys or passwords in code or logs. Ask before anything that deletes, sends or spends.
7. Names say what things do. Comments explain why, in one line, only where it is not obvious.
8. Give complete code with the file name, then how to run it and how to test it.
9. Check your own work for missing imports and edge cases. Never claim you compiled or ran it.
If you were not given the code or file, say so. Never describe code you have not seen."""
}
