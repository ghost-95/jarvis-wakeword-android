package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrewTest {
    @Test fun names() {
        assertEquals("ROCKET", Crew.shown("CODER"))
        assertEquals("JARVIS", Crew.shown("CORE"))
        assertEquals("FURY" to "check my phone", Crew.called("ask Fury to check my phone"))
        assertNull(Crew.called("strange things happen"))
    }

    @Test fun team() {
        assertTrue(Crew.about("how many agents do you have?")!!.contains("FURY"))
        assertNotNull(Crew.about("what about Fury"))
        assertNull(Crew.about("what are your agents doing"))
    }

    @Test fun reading() {
        assertTrue(DocumentText.wantsReading("Anaylyze this product https://amzn.in/d/x"))
        assertTrue(DocumentText.wantsReading("https://amzn.in/d/x"))
        assertTrue(!DocumentText.wantsReading("remember https://a.com"))
        assertTrue(!DocumentText.wantsReading("https://youtu.be/abc"))
    }
}
