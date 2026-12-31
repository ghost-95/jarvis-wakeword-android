package com.jarvis.wakeword

/** Agent voices, the sky behind the app and font choices. Plain Kotlin, so it can be tested. */
object Style {

    class Tone(val pitch: Float, val rate: Float, val voice: Int)

    private val TONES = mapOf(
        "CORE" to Tone(0.92f, 1.0f, 0), "MEMORY" to Tone(1.12f, 0.95f, 1), "SCOUT" to Tone(1.0f, 1.1f, 2),
        "CHRONOS" to Tone(0.8f, 0.95f, 3), "DEVICE" to Tone(1.05f, 1.05f, 4), "SENTINEL" to Tone(0.72f, 0.92f, 1),
        "BRIEF" to Tone(1.18f, 1.02f, 2), "MUSIC" to Tone(1.28f, 1.05f, 3), "LOCATE" to Tone(0.98f, 1.0f, 4),
        "BUSINESS" to Tone(0.86f, 1.04f, 2), "CREATOR" to Tone(1.22f, 1.08f, 1)
    )

    fun tone(agent: String) = TONES[agent] ?: TONES[agent.hashCode().mod(TONES.size).let { TONES.keys.toList()[it] }]!!

    enum class Sky { DAWN, DAY, DUSK, NIGHT }
    enum class Weather { CLEAR, CLOUD, RAIN, STORM, SNOW, FOG }

    fun sky(hour: Int) = when (hour) {
        in 5..7 -> Sky.DAWN
        in 8..16 -> Sky.DAY
        in 17..19 -> Sky.DUSK
        else -> Sky.NIGHT
    }

    /** From the weather codes Open-Meteo uses. */
    fun weather(code: Int) = when (code) {
        0, 1 -> Weather.CLEAR
        2, 3 -> Weather.CLOUD
        45, 48 -> Weather.FOG
        in 51..67, in 80..82 -> Weather.RAIN
        in 71..77, 85, 86 -> Weather.SNOW
        in 95..99 -> Weather.STORM
        else -> Weather.CLEAR
    }

    /** Label to Android font family name. */
    val FONTS = listOf(
        "Standard" to "sans-serif", "Light" to "sans-serif-light", "Narrow" to "sans-serif-condensed",
        "Rounded" to "casual", "Book" to "serif", "Code" to "monospace"
    )
    val SIZES = listOf("Small" to 0.9f, "Normal" to 1.0f, "Large" to 1.12f, "Very large" to 1.25f)
}
