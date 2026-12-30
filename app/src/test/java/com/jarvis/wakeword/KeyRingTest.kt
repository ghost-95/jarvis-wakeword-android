package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRingTest {

    private class Sealed : SecretBox {
        val saved = mutableMapOf<String, String>()
        var broken = false
        var unreadable = false
        var writes = 0
        override fun has(name: String) = name in saved
        override fun read(name: String) = if (unreadable) "" else saved[name].orEmpty()
        override fun write(name: String, value: String): Boolean {
            if (broken) throw IllegalStateException("no key store")
            writes++
            if (value.isBlank()) saved.remove(name) else saved[name] = value
            return true
        }
    }

    private class Plain : PlainBox {
        val saved = mutableMapOf<String, String>()
        override fun read(name: String) = saved[name].orEmpty()
        override fun remove(name: String) { saved.remove(name) }
    }

    private val sealed = Sealed()
    private val plain = Plain()
    private val ring = KeyRing(sealed, plain)

    @Test fun savesReadsUpdatesAndDeletes() {
        assertTrue(ring.set("gemini", " one "))
        assertEquals("one", ring.get("gemini"))
        assertTrue(ring.set("gemini", "two"))
        assertEquals("two", ring.get("gemini"))
        assertTrue(ring.set("gemini", ""))
        assertEquals(KeyState.MISSING, ring.state("gemini"))
    }

    @Test fun movesAPlainKeyOnce() {
        plain.saved["tavily"] = "old"
        assertEquals("old", ring.get("tavily"))
        assertEquals("old", ring.get("tavily"))
        assertTrue(plain.saved.isEmpty())
        assertEquals(1, sealed.writes)
    }

    @Test fun keepsThePlainKeyWhenEncryptionFails() {
        plain.saved["gemini"] = "old"
        sealed.broken = true
        assertEquals("old", ring.get("gemini"))
        assertEquals("old", plain.saved["gemini"])
        assertEquals(KeyState.NOT_SECURED, ring.state("gemini"))
        assertFalse(ring.set("gemini", "new"))
        assertEquals("old", ring.get("gemini"))
    }

    @Test fun reportsMissingAndDamagedKeys() {
        assertEquals(KeyState.MISSING, ring.state("gemini"))
        ring.set("gemini", "one")
        sealed.unreadable = true
        assertEquals(KeyState.UNREADABLE, ring.state("gemini"))
    }
}
