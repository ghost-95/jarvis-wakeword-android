package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkTest {

    @Test
    fun conversationWords() {
        assertTrue(Talk.wantsRepeat("Say that again?"))
        assertTrue(Talk.wantsTime("Hold on."))
        assertTrue(Talk.onlyFiller("Umm..."))
        assertFalse(Talk.onlyFiller("um what is the time"))
        assertEquals(12_000, Talk.followUpWait("Shall I?", false))
        assertEquals("Title\none link", Talk.speakable("## Title\n- **one** [link](https://a.com)"))
    }

    @Test
    fun greetings() {
        assertEquals("Good morning, Ravi.", Greet.hello(8, "Ravi"))
        assertTrue("One thing" in Greet.events(1, "5 PM, call"))
        assertTrue(Greet.isReturn(10_000, 5_000))
        assertFalse(Greet.isReturn(10_000, 0))
        Greet.closing(10, -7)
    }

    @Test
    fun pagesAreReducedToRelevantText() {
        val long = "The repo rate was kept unchanged at the meeting, the central bank said on Friday."
        val html = "<nav>repo rate menu that is long enough to pass the length filter for paragraphs</nav>" +
            "<script>var x=1</script><p>$long</p><p>Buy now</p>"
        assertEquals(long, PageText.relevant(html, "repo rate"))
        assertFalse(PageText.publicHost("192.168.1.1"))
        assertFalse(PageText.publicHost("localhost"))
        assertTrue(PageText.publicHost("www.rbi.org.in"))
    }
}
