package com.jarvis.wakeword

/** Words for the greeting. Plain Kotlin, so they can be tested. */
object Greet {

    fun hello(hour: Int, name: String): String = when (hour) {
        in 5..11 -> "Good morning, $name."
        in 12..16 -> "Good afternoon, $name."
        in 17..21 -> "Good evening, $name."
        else -> "You are up late, $name."
    }

    fun closing(hour: Int, pick: Int): String {
        if (hour >= 22 || hour < 5) return "Tell me what you need, then get some rest."
        val lines = listOf("What shall we do?", "Where shall we start?", "What is on your mind?", "Ready when you are.")
        return lines[Math.floorMod(pick, lines.size)]
    }

    fun events(count: Int, next: String) = when (count) {
        0 -> ""
        1 -> " One thing is left today: $next."
        else -> " You have $count things left today. Next is $next."
    }

    /** Opened again soon after a greeting: keep it short. */
    fun isReturn(now: Long, last: Long) = last > 0 && now - last in 0 until 3 * 3_600_000L
}
