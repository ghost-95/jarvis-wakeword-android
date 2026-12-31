package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhasesTest {

    @Test
    fun officialSitesRankAboveForums() {
        assertTrue(SearchQuality.credibility("rbi.gov.in") > SearchQuality.credibility("reddit.com"))
        assertEquals(0, SearchQuality.credibility("notreddit.com.example"))
    }

    @Test
    fun copiedStoriesAndOldDates() {
        val story = "India won the match by six wickets on Thursday after a fine innings from the captain today"
        assertTrue(SearchQuality.sameStory(story, story))
        assertFalse(SearchQuality.sameStory(story, "Gold prices fell sharply this week as the dollar rose against most currencies"))
        assertTrue("days old" in SearchQuality.ageNote("2026-01-01", 1_798_700_000_000))
        assertEquals(listOf("https://a.com/x"), SearchQuality.links("see (https://a.com/x). and https://a.com/x"))
    }

    @Test
    fun onlyDirectPriceQuestionsUseTheMarketFeed() {
        assertEquals(Market.Item.GOLD, Market.asked("What is the gold price today?"))
        assertEquals(Market.Item.NIFTY, Market.asked("nifty"))
        assertNull(Market.asked("gold"))
        assertNull(Market.asked("why did the gold price fall"))
        assertTrue("10 g" in Market.line(Market.Item.GOLD, 2000.0, 80.0))
    }

    @Test
    fun highRiskNeedsTheSameCallApproved() {
        val spec = ToolRules.Spec("x", "x", "x", "none", ToolRules.Risk.HIGH, 5)
        assertFalse(ToolRules.allowed(spec, "a", true, 0))
        assertFalse(ToolRules.allowed(spec, "b", true, 1))
        assertTrue(ToolRules.allowed(spec, "b", true, 2))
        assertFalse(ToolRules.allowed(spec, "b", true, 3))
    }
}
