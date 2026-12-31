package com.jarvis.wakeword

/** What every tool must declare, and when a person has to say yes first. Plain Kotlin. */
object ToolRules {

    enum class Risk { LOW, MEDIUM, HIGH }

    class Spec(
        val id: String,
        val description: String,
        val input: String,
        val permission: String,
        val risk: Risk,
        val timeoutSeconds: Int,
        val result: String = "text"
    )

    private const val LASTS = 120_000L
    private var waiting: Triple<String, String, Long>? = null

    /** True when this exact call may run now. A high risk call is held until it is approved. */
    @Synchronized
    fun allowed(spec: Spec, input: String, approval: Boolean, now: Long): Boolean {
        if (spec.risk != Risk.HIGH) return true
        val held = waiting
        if (approval && held != null && held.first == spec.id && held.second == input && now - held.third < LASTS) {
            waiting = null
            return true
        }
        waiting = Triple(spec.id, input, now)
        return false
    }
}
