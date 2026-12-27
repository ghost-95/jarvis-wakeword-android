package com.jarvis.wakeword

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** The single backup voice from the phone, for when Fish Audio cannot be reached. */
object Voices {

    fun apply(context: Context, tts: TextToSpeech?) {
        if (tts == null) return
        runCatching {
            // A listed voice that is not downloaded stays silent, so skip those
            val installed = tts.voices.orEmpty().filter {
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            val voice = listOf("en-gb-x-rjs-local", "en-gb-x-gbd-local", "en-gb-x-gbb-local")
                .firstNotNullOfOrNull { name -> installed.firstOrNull { it.name == name } }
            if (voice != null) tts.voice = voice else tts.language = Locale.UK
            if (Brain.prefs(context).getString("lang", "") == "hindi") tts.language = Locale("hi", "IN")
            tts.setPitch(0.92f)
            tts.setSpeechRate(1.0f)
        }
    }
}
