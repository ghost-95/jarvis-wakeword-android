package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleTest {

    @Test fun agentsSoundDifferent() {
        assertTrue(Style.tone("SCOUT").pitch != Style.tone("CHRONOS").pitch)
        assertTrue(Style.tone("UNKNOWN").pitch > 0f)
    }

    @Test fun skyFollowsClockAndWeather() {
        assertEquals(Style.Sky.DUSK, Style.sky(18))
        assertEquals(Style.Sky.NIGHT, Style.sky(2))
        assertEquals(Style.Weather.RAIN, Style.weather(61))
        assertEquals(Style.Weather.STORM, Style.weather(95))
    }

    @Test fun lessonsReachTheRightAgent() {
        val mine = Lessons.parse("teach scout to give prices in rupees")!!
        val shared = Lessons.parse("Jarvis teach everyone that I like short answers")!!
        assertEquals("SCOUT", mine.agent)
        assertEquals("", shared.agent)
        val all = Lessons.read(Lessons.write(listOf(mine, shared)))
        assertTrue(Lessons.forAgent(all, "SCOUT").contains("rupees"))
        assertTrue(!Lessons.forAgent(all, "DEVICE").contains("rupees"))
        assertNull(Lessons.parse("teach me Spanish"))
    }
}
