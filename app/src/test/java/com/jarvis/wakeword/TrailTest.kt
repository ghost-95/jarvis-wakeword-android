package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailTest {
    @Test fun distanceIgnoresNoise() {
        val a = Trail.Point(19.0, 73.0, 0)
        val noise = Trail.Point(19.00005, 73.0, 1)
        val far = Trail.Point(19.01, 73.0, 2)
        assertTrue(Trail.length(listOf(a, noise, far)) in 1100.0..1120.0)
        assertEquals(far, Trail.read(Trail.write(far)))
    }

    @Test fun commands() {
        assertEquals(Trail.Ask.Start, Trail.parse("start tracking"))
        assertEquals(Trail.Ask.Stop, Trail.parse("Stop tracking."))
        assertEquals(Trail.Ask.Save("home"), Trail.parse("save this place as Home"))
        assertEquals(Trail.Ask.Remind("buy milk", "home"), Trail.parse("remind me to buy milk when I reach home"))
        assertNull(Trail.parse("remind me to buy milk at 5"))
    }
}
