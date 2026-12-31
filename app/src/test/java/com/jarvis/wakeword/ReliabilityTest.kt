package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReliabilityTest {

    @Test
    fun rateLimitedServiceGoesLastThenReturns() {
        Health.failed("alpha", "The server returned error 429.", now = 1_000)
        assertEquals(listOf("beta", "alpha"), Health.order(listOf("alpha", "beta"), now = 2_000))
        assertEquals(listOf("alpha", "beta"), Health.order(listOf("alpha", "beta"), now = 200_000))
        Health.worked("alpha")
    }

    @Test
    fun badKeyIsNotRested() {
        assertEquals(0L, Health.restFor("The server returned error 401."))
        assertTrue(Health.restFor("The server returned error 503.") > 0)
    }

    @Test
    fun rareWordsWinInRecall() {
        val memories = listOf("My car is red", "My project budget is small", "My sister likes my project")
        val picked = Recall.pick("what was the budget for the project", memories, setOf("the", "was", "for", "what"), 2)
        assertEquals("My project budget is small", picked.first())
    }

    @Test
    fun recallMatchesPlurals() {
        assertEquals(Recall.words("meetings", emptySet()), Recall.words("meeting", emptySet()))
        assertFalse(Recall.words("class", emptySet()).contains("clas"))
    }
}
