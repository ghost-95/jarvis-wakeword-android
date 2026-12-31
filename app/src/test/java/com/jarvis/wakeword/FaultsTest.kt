package com.jarvis.wakeword

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaultsTest {

    @Test
    fun keysNeverStayInTheLog() {
        val shown = Faults.scrub("GET https://x.test/a?key=AIzaSyD1234567890abcdef failed, Bearer abc.def-ghi")
        assertFalse("AIza" in shown)
        assertFalse("abc.def" in shown)
    }

    @Test
    fun commonErrorsAreExplained() {
        assertTrue("limit" in Faults.explain("error 429 from server").first)
        assertTrue("internet" in Faults.explain("Unable to resolve host").first)
        assertTrue("recognise" in Faults.explain("file 14290 broke").first)
    }
}
