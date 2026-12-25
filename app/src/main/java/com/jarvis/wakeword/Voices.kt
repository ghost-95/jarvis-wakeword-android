package com.jarvis.wakeword

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/** Picks a voice for each agent from the voices installed on the phone. */
object Voices {

    const val MAIN = "MAIN"

    // Pitch and speed give every agent its own character
    private val style = mapOf(
        "CORE" to (0.92f to 1.00f), "MEMORY" to (1.05f to 0.95f), "SCOUT" to (1.00f to 1.10f),
        "CHRONOS" to (0.85f to 0.95f), "DEVICE" to (0.95f to 1.12f), "BRIEF" to (0.90f to 1.02f),
        "MUSIC" to (1.12f to 1.05f), "VISION" to (1.08f to 1.00f), "FILES" to (0.88f to 1.00f),
        "LINGUA" to (1.02f to 0.90f), "PLANNER" to (0.90f to 0.96f), "CODER" to (0.82f to 1.05f),
        "TUTOR" to (1.00f to 0.88f), "COACH" to (1.10f to 0.95f)
    )

    fun list(tts: TextToSpeech?): List<Voice> = runCatching {
        tts?.voices.orEmpty()
            .filter { it.locale.language in listOf("en", "hi") }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(compareBy({ it.locale.toLanguageTag() != "en-GB" }, { it.name }))
    }.getOrDefault(emptyList())

    fun label(voice: Voice) = voice.locale.getDisplayName(Locale.US) + "  ·  " +
        voice.name.substringAfter("-x-").removeSuffix("-local").removeSuffix("-network") +
        if (voice.isNetworkConnectionRequired) " (online)" else ""

    fun pitch(context: Context, agent: String) = Brain.prefs(context)
        .getFloat("pitch_$agent", style[agent]?.first ?: 0.92f)

    fun speed(context: Context, agent: String) = Brain.prefs(context)
        .getFloat("speed_$agent", style[agent]?.second ?: 1.0f)

    fun apply(context: Context, tts: TextToSpeech?, agent: String) {
        if (tts == null) return
        val prefs = Brain.prefs(context)
        val own = prefs.getString("voice_$agent", null)
        val wanted = own ?: prefs.getString("voice_$MAIN", null)
        val voices = list(tts)
        // Default: a British voice usually heard as male on Google's speech engine
        var voice = voices.firstOrNull { it.name == wanted }
            ?: listOf("en-gb-x-rjs-local", "en-gb-x-gbd-local", "en-gb-x-gbb-local")
                .firstNotNullOfOrNull { name -> voices.firstOrNull { it.name == name } }
        val index = style.keys.indexOf(agent)
        if (own == null && index > 0) {
            // Take turns between accents so neighbouring agents sound different
            val others = voices
                .filter { !it.isNetworkConnectionRequired && it.locale.language == "en" }
                .filter { it.name != voice?.name }
                .groupBy { it.locale.country }.values
                .flatMap { group -> group.mapIndexed { place, item -> place to item } }
                .sortedBy { it.first }
                .map { it.second }
            if (others.isNotEmpty()) voice = others[(index - 1) % others.size]
        }
        runCatching {
            if (voice != null) tts.voice = voice else tts.language = Locale.UK
        if (prefs.getString("lang", "") == "hindi") tts.language = Locale("hi", "IN")
            tts.setPitch(pitch(context, agent))
            tts.setSpeechRate(speed(context, agent))
        }
    }
}
