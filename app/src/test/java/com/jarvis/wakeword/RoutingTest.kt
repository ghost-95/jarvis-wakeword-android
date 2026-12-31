package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {

    @Test
    fun imageIsNotSentToProviderWithoutFileSupport() {
        val plan = Routing.files(
            "groq",
            setOf("groq"),
            listOf(Routing.Item("photo.png", "image/png", false, 1024))
        )
        assertEquals(Routing.Way.REFUSE, plan.way)
    }

    @Test
    fun textAttachmentCanUseConfiguredTextProvider() {
        val plan = Routing.files(
            "groq",
            setOf("groq"),
            listOf(Routing.Item("notes.txt", "text/plain", true, 100))
        )
        assertEquals(Routing.Way.TEXT, plan.way)
    }

    @Test
    fun imageUsesGeminiWhenAvailable() {
        val plan = Routing.files(
            "auto",
            setOf("gemini", "groq"),
            listOf(Routing.Item("photo.png", "image/png", false, 1024))
        )
        assertEquals(Routing.Way.GEMINI, plan.way)
    }

    @Test
    fun fileLimitIsEnforced() {
        val files = List(Routing.MAX_FILES + 1) {
            Routing.Item("note.txt", "text/plain", true, 10)
        }
        assertEquals(
            Routing.Way.REFUSE,
            Routing.files("auto", setOf("groq"), files).way
        )
    }

    @Test
    fun inlineAttachmentWarnsWhenTruncated() {
        val result = Routing.inline("Review this", listOf("large.txt" to "x".repeat(100)), 20)
        assertTrue(result.contains("[Cut short"))
    }
}
