package com.jarvis.wakeword

import java.util.Calendar

/** Finds a time in a spoken sentence: "tomorrow at 5 pm", "in 20 minutes", "on Monday at 9". */
object When {

    /** [time] in epoch millis, [rest] is the sentence without the time words. */
    data class Found(val time: Long, val rest: String, val daily: Boolean)

    private val weekdays =
        listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
    private val ignore = RegexOption.IGNORE_CASE

    private val everyDay = Regex("\\b(every ?day|daily|each day|every (?=morning|evening|night))\\b ?", ignore)
    private val relative = Regex(
        "\\b(?:in|after) (an?|half an|\\d+) ?(minutes?|mins?|hours?|hrs?|days?)\\b", ignore
    )
    private val day = Regex(
        "\\b(?:on |this |next )?(today|tonight|(?:the )?day after tomorrow|tomorrow|" +
            weekdays.joinToString("|") + ")\\b", ignore
    )
    private val clock = Regex(
        "(?<![\\d:.])\\b(at |by |around |for )?(\\d{1,2})(?:[:.](\\d{2}))? ?" +
            "(a\\.?m\\.?|p\\.?m\\.?|o'?clock)?(?![\\da-z])", ignore
    )
    private val part = Regex(
        "\\b(?:in the |at |this )?(morning|afternoon|evening|night|noon|midnight)\\b", ignore
    )

    fun parse(text: String, now: Calendar = Calendar.getInstance()): Found? {
        var left = text
        val daily = everyDay.containsMatchIn(left)
        left = everyDay.replace(left, " ")

        relative.find(left)?.let { match ->
            val amount = match.groupValues[1].lowercase()
            val unit = match.groupValues[2].lowercase()
            val minutes = when {
                unit.startsWith("d") -> 24 * 60.0
                unit.startsWith("h") -> 60.0
                else -> 1.0
            } * when {
                amount.startsWith("half") -> 0.5
                amount.startsWith("a") -> 1.0
                else -> amount.toDouble()
            }
            val time = now.timeInMillis + (minutes * 60_000).toLong()
            return Found(time, tidy(left.removeRange(match.range)), daily)
        }

        var dayWord: String? = null
        day.find(left)?.let {
            dayWord = it.groupValues[1].lowercase().removePrefix("the ")
            left = left.replaceRange(it.range, " ")
        }
        var partWord: String? = if (dayWord == "tonight") "night" else null
        part.find(left)?.let {
            partWord = it.groupValues[1].lowercase()
            left = left.replaceRange(it.range, " ")
        }
        // A bare number is only a time with "at", minutes or am/pm next to it
        val time = clock.findAll(left).firstOrNull {
            val hour = it.groupValues[2].toInt()
            val marked = it.groupValues[1].isNotEmpty() || it.groupValues[3].isNotEmpty() ||
                it.groupValues[4].isNotEmpty()
            marked && hour <= 23 && (it.groupValues[3].toIntOrNull() ?: 0) <= 59
        }
        if (time != null) left = left.replaceRange(time.range, " ")
        if (dayWord == null && partWord == null && time == null) return null

        var hour: Int
        var minute = 0
        var unsure = false
        if (time != null) {
            hour = time.groupValues[2].toInt()
            minute = time.groupValues[3].toIntOrNull() ?: 0
            val suffix = time.groupValues[4].lowercase()
            val late = partWord in listOf("afternoon", "evening", "night")
            when {
                suffix.startsWith("p") -> if (hour < 12) hour += 12
                suffix.startsWith("a") -> if (hour == 12) hour = 0
                late -> if (hour < 12) hour += 12
                partWord == null && hour in 1..11 -> unsure = true
            }
        } else {
            hour = when (partWord) {
                "morning" -> 9
                "noon" -> 12
                "afternoon" -> 15
                "evening" -> 18
                "night" -> 20
                "midnight" -> 0
                else -> 9
            }
        }

        val at = now.clone() as Calendar
        at.set(Calendar.HOUR_OF_DAY, hour)
        at.set(Calendar.MINUTE, minute)
        at.set(Calendar.SECOND, 0)
        at.set(Calendar.MILLISECOND, 0)
        val named = dayWord
        when {
            named == null -> if (!at.after(now)) {
                // "at 5" said in the afternoon means 5 pm
                if (unsure) at.add(Calendar.HOUR_OF_DAY, 12)
                if (!at.after(now)) {
                    if (unsure) at.add(Calendar.HOUR_OF_DAY, -12)
                    at.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            named == "today" || named == "tonight" ->
                if (unsure && !at.after(now)) at.add(Calendar.HOUR_OF_DAY, 12)
            named == "tomorrow" -> at.add(Calendar.DAY_OF_YEAR, 1)
            named == "day after tomorrow" -> at.add(Calendar.DAY_OF_YEAR, 2)
            else -> {
                val target = weekdays.indexOf(named) + 1
                var ahead = (target - now.get(Calendar.DAY_OF_WEEK) + 7) % 7
                if (ahead == 0 && !at.after(now)) ahead = 7
                at.add(Calendar.DAY_OF_YEAR, ahead)
            }
        }
        return Found(at.timeInMillis, tidy(left), daily)
    }

    private val edges = Regex("^(?:(?:at|on|to|for|by|that|about|and|,|\\.)\\s+)+|(?:\\s+(?:at|on|to|for|by|and))+$", ignore)

    private fun tidy(text: String): String {
        var result = text.replace(Regex("\\s+"), " ").trim().trim(',', '.', '?', '!').trim()
        result = edges.replace("$result", "").trim()
        return result
    }
}
