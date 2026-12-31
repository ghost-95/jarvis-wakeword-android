package com.jarvis.wakeword

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** The phone's voice, used when Fish Audio is not. Each agent has its own tone. */
object Voices {

    fun apply(context: Context, tts: TextToSpeech?) {
        if (tts == null) return
        runCatching {
            // A listed voice that is not downloaded stays silent, so skip those
            val installed = tts.voices.orEmpty().filter {
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            val tone = Style.tone(Brain.agent.name)
            val preferred = listOf("en-gb-x-rjs-local", "en-gb-x-gbd-local", "en-gb-x-gbb-local",
                "en-us-x-iom-local", "en-in-x-ene-local")
                .mapNotNull { name -> installed.firstOrNull { it.name == name } }
            if (preferred.isNotEmpty()) tts.voice = preferred[tone.voice % preferred.size]
            else tts.language = Locale.UK
            if (Brain.prefs(context).getString("lang", "") == "hindi") tts.language = Locale("hi", "IN")
            tts.setPitch(tone.pitch)
            tts.setSpeechRate(tone.rate)
        }
    }
}
