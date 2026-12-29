package com.jarvis.wakeword

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KokoroTtsPolicyTest {
    @Test
    fun usesKokoroForEnglishUnlessAnotherLanguageIsSelected() {
        assertTrue(KokoroTtsPolicy.supportsEnglish("Hello, Jarvis.", ""))
        assertTrue(KokoroTtsPolicy.supportsEnglish("Hello, Jarvis.", "english"))
        assertFalse(KokoroTtsPolicy.supportsEnglish("Hello, Jarvis.", "hindi"))
        assertFalse(KokoroTtsPolicy.supportsEnglish("Hello, Jarvis.", "hinglish"))
    }

    @Test
    fun keepsHindiAndHinglishOnPhoneVoice() {
        assertTrue(KokoroTtsPolicy.prefersPhoneVoice("Namaste", "hindi"))
        assertTrue(KokoroTtsPolicy.prefersPhoneVoice("Kaise ho", "hinglish"))
        assertTrue(KokoroTtsPolicy.prefersPhoneVoice("नमस्ते", ""))
        assertFalse(KokoroTtsPolicy.prefersPhoneVoice("Hello, Jarvis.", "english"))
    }
}
