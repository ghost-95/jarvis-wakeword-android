package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRingTest {

    private class FakeSecret : SecretBox {
        val values = mutableMapOf<String, String>()
        override fun has(name: String) = values.containsKey(name)
        override fun read(name: String) = values[name].orEmpty()
        override fun write(name: String, value: String): Boolean {
            if (value.isEmpty()) values.remove(name) else values[name] = value
            return true
        }
    }

    private class FakePlain : PlainBox {
        val values = mutableMapOf<String, String>()
        override fun read(name: String) = values[name].orEmpty()
        override fun remove(name: String) { values.remove(name) }
    }

    @Test
    fun legacyKeyMigratesAndPlainCopyIsRemoved() {
        val secret = FakeSecret()
        val plain = FakePlain()
        plain.values["gemini"] = " old-key "
        val ring = KeyRing(secret, plain)

        assertEquals("old-key", ring.get("gemini"))
        assertEquals("old-key", secret.read("gemini"))
        assertFalse(plain.values.containsKey("gemini"))
    }

    @Test
    fun failedEncryptedWriteKeepsLegacyCopy() {
        val secret = object : SecretBox {
            override fun has(name: String) = false
            override fun read(name: String) = ""
            override fun write(name: String, value: String) = false
        }
        val plain = FakePlain()
        plain.values["gemini"] = "old-key"

        assertEquals("old-key", KeyRing(secret, plain).get("gemini"))
        assertTrue(plain.values.containsKey("gemini"))
    }

    @Test
    fun blankValueRemovesKey() {
        val secret = FakeSecret()
        val plain = FakePlain()
        secret.values["gemini"] = "old-key"
        val ring = KeyRing(secret, plain)

        assertTrue(ring.set("gemini", " "))
        assertEquals("", ring.get("gemini"))
    }
}
