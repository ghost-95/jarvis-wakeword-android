package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceFlowTest {

    @Test
    fun noiseAndGoodbyesEndAFollowUp() {
        assertTrue(VoiceFlow.endsFollowUp("Thank you."))
        assertTrue(VoiceFlow.endsFollowUp("No, thanks"))
        assertTrue(VoiceFlow.endsFollowUp(" . "))
        assertFalse(VoiceFlow.endsFollowUp("And tomorrow?"))
        assertFalse(VoiceFlow.endsFollowUp("मौसम कैसा है"))
    }

    @Test
    fun longSentencesFinishSooner() {
        assertEquals(1800, VoiceFlow.silenceNeeded(400))
        assertEquals(1200, VoiceFlow.silenceNeeded(2000))
    }

    @Test
    fun reportAveragesDelay() {
        val numbers = mapOf("answers" to 2, "answer_millis" to 5000, "wakes" to 3)
        val text = VoiceFlow.report { numbers[it] ?: 0 }
        assertTrue("Wake-ups: 3" in text)
        assertTrue("2.5s" in text)
    }
}
