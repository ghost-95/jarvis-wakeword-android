from pathlib import Path
from datetime import datetime
import shutil
import sys

path = Path("app/src/main/java/com/jarvis/wakeword/AgentHub.kt")

if not path.exists():
    sys.exit("ERROR: AgentHub.kt not found.")

source = path.read_text()

start_marker = "    private val topics = listOf("
end_marker = "    /** Real checks only. */"

start = source.find(start_marker)
end = source.find(end_marker, start + len(start_marker))

if start < 0 or end < 0:
    sys.exit("ERROR: Agent routing section not found. No changes made.")

new_routing = r'''    /**
     * Intent-based specialist routing.
     * Multiple matching signals increase confidence.
     * Ties remain with CORE instead of guessing.
     */
    private val topicRules = listOf(
        "LINGUA" to listOf(
            Regex("\\b(translate|translation|translator|pronunciation)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(how (do|would) (i|you) say|meaning of .+ in (hindi|english))\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(hindi mein|english mein|hindi me|english me|kaise bolte|anuvaad|anuvad|iska matlab)\\b", RegexOption.IGNORE_CASE)
        ),
        "COACH" to listOf(
            Regex("\\b(reply to|what should i say|respond to|what do i reply)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(draft|write|compose) (a )?(message|reply|response|email)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(kya jawab doon|kya reply karun|jawab likho|message ka reply|reply bana do)\\b", RegexOption.IGNORE_CASE)
        ),
        "CODER" to listOf(
            Regex("\\b(code|coding|program|programming|debug|debugging|compile|compiler)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(python|kotlin|javascript|java|gradle|sql|stack trace)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(api|function|class|script|software|app build|build apk)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(error|exception|crash|bug)\\b.{0,50}\\b(fix|solve|debug|code|build)\\b", RegexOption.IGNORE_CASE)
        ),
        "TUTOR" to listOf(
            Regex("\\b(teach me|help me learn|quiz me|practice question|lesson)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(explain|understand|learn)\\b.{0,60}\\b(concept|topic|how|why|what)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(how does .+ work|why does .+ happen)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(samjhao|samjha do|sikhao|mujhe sikhao|quiz lo)\\b", RegexOption.IGNORE_CASE)
        ),
        "PLANNER" to listOf(
            Regex("\\b(roadmap|study schedule|action plan|project plan|weekly plan|milestones)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(plan|organize|schedule)\\b.{0,60}\\b(project|week|study|work|goal|routine)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(strategy|time table|timetable|yojana|plan banao|schedule banao)\\b", RegexOption.IGNORE_CASE)
        )
    )

    /** Select only when one specialist has a clear signal advantage. */
    fun classify(message: String): Agent? {
        val scores = topicRules.map { (name, rules) ->
            name to rules.count { it.containsMatchIn(message) }
        }.sortedByDescending { it.second }

        if (scores.isEmpty() || scores[0].second == 0) return null

        if (scores.size > 1 && scores[0].second == scores[1].second) {
            return null
        }

        return byName(scores[0].first)
    }

'''

updated = source[:start] + new_routing + source[end:]

if updated == source or "private val topicRules" not in updated:
    sys.exit("ERROR: Routing replacement verification failed.")

backup = path.with_name(
    f"AgentHub.kt.backup-{datetime.now():%Y%m%d-%H%M%S}"
)
shutil.copy2(path, backup)

try:
    path.write_text(updated)
    check = path.read_text()

    if check.count("private val topicRules") != 1:
        raise RuntimeError("Routing rules verification failed.")
    if check.count("fun classify(message: String)") != 1:
        raise RuntimeError("Classifier verification failed.")
    if "private val topics = listOf(" in check:
        raise RuntimeError("Old classifier was not fully replaced.")

    print("SUCCESS: Context-aware agent routing installed.")
    print("English, Hindi and Hinglish intent patterns added.")
    print("Ambiguous requests safely remain with CORE.")
    print("Explicit agent addressing remains unchanged.")
    print(f"Backup: {backup}")

except Exception as error:
    shutil.copy2(backup, path)
    print(f"ERROR: {error}")
    print("Original AgentHub.kt restored.")
    sys.exit(1)
