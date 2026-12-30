package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {

    private val photo = Routing.Item("a.jpg", "image/jpeg", false, 10)
    private val notes = Routing.Item("a.txt", "text/plain", true, 10)

    @Test fun geminiOnly() {
        assertEquals(listOf("gemini"), Routing.order("auto", true, false, setOf("gemini")))
        assertNull(Routing.problem("auto", setOf("gemini")))
    }

    @Test fun worksWithoutGemini() {
        assertEquals(listOf("openrouter", "groq"), Routing.order("auto", false, true, setOf("groq", "openrouter")))
        assertNull(Routing.problem("groq", setOf("groq")))
    }

    @Test fun aChosenServiceIsTheOnlyOne() {
        assertEquals(listOf("groq"), Routing.order("groq", false, false, setOf("gemini", "groq")))
        assertNotNull(Routing.problem("openrouter", setOf("gemini")))
        assertNotNull(Routing.problem("auto", emptySet()))
    }

    @Test fun oneAndManyFiles() {
        val ready = setOf("gemini")
        assertEquals(Routing.Way.GEMINI, Routing.files("auto", ready, listOf(photo)).way)
        assertEquals(Routing.Way.GEMINI, Routing.files("auto", ready, listOf(photo, notes)).way)
        assertEquals(Routing.Way.REFUSE, Routing.files("auto", ready, List(21) { notes }).way)
    }

    @Test fun picturesAreNeverSentElsewhere() {
        assertEquals(Routing.Way.REFUSE, Routing.files("groq", setOf("gemini", "groq"), listOf(photo)).way)
        assertEquals(Routing.Way.REFUSE, Routing.files("auto", setOf("groq"), listOf(photo, notes)).way)
    }

    @Test fun textFilesWorkWithoutGemini() {
        assertEquals(Routing.Way.TEXT, Routing.files("auto", setOf("groq"), listOf(notes)).way)
        val sent = Routing.inline("Q", listOf("a.txt" to "x".repeat(100)), limit = 10)
        assertTrue(sent.contains("Cut short"))
    }

    @Test fun unsupportedAndHugeFilesAreRefused() {
        val zip = Routing.Item("a.zip", "application/zip", false, 10)
        val huge = Routing.Item("b.mp4", "video/mp4", false, Routing.MAX_BYTES + 1)
        assertTrue(Routing.files("auto", setOf("gemini"), listOf(zip)).why.contains("a.zip"))
        assertEquals(Routing.Way.REFUSE, Routing.files("auto", setOf("gemini"), listOf(huge)).way)
    }

    @Test fun keysStayOutOfBackups() {
        assertFalse(Routing.inBackup("gemini"))
        assertFalse(Routing.inBackup("tavily"))
        assertTrue(Routing.inBackup("ai_provider"))
    }
}
