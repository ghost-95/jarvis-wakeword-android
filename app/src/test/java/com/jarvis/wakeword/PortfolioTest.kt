package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioTest {

    private fun add(words: String) = Portfolio.parseAdd(words)

    @Test fun readsEveryKind() {
        assertEquals(Portfolio.Holding(Portfolio.Kind.NSE, "TCS", 10.0, 3500.0), add("add 10 TCS shares at 3,500"))
        assertEquals(Portfolio.Kind.US, add("add 2 AAPL us shares at 180")!!.kind)
        assertEquals("bitcoin", add("I bought 0.05 btc at 6000000")!!.name)
        assertEquals("parag parikh flexi cap", add("add 120 units of parag parikh flexi cap fund at 70")!!.name)
    }

    @Test fun leavesOtherSentencesAlone() {
        assertNull(add("add stock 10 soap"))
        assertNull(add("add 2 eggs at 7"))
        assertNull(add("spent 200 on food"))
        assertTrue(!Portfolio.wantsSummary("show my missions"))
        assertTrue(Portfolio.wantsSummary("how is my portfolio doing?"))
    }

    @Test fun averagesAndSaves() {
        val first = add("add 10 TCS shares at 100")!!
        val all = Portfolio.add(listOf(first), add("add 10 tcs shares at 200")!!)
        assertEquals(20.0, all.single().quantity, 0.001)
        assertEquals(150.0, all.single().cost, 0.001)
        assertEquals(all, Portfolio.read(Portfolio.write(all)))
    }

    @Test fun readsABrokerFile() {
        val csv = "\"Instrument\",\"Qty.\",\"Avg. cost\",\"LTP\"\n\"INFY\",\"5\",\"1,400.50\",\"1500\""
        val found = Portfolio.csv(csv)
        assertEquals("INFY", found.single().name)
        assertEquals(1400.50, found.single().cost, 0.001)
        assertTrue(Portfolio.csv("a,b,c\n1,2,3").isEmpty())
    }

    @Test fun totalsLeaveOutMissingPrices() {
        val all = listOf(add("add 10 TCS shares at 100")!!, add("add 1 AAPL us shares at 100")!!)
        val text = Portfolio.summary(all, listOf(Portfolio.Price(110.0, "today"), null))
        assertTrue(text.contains("Total in ₹: ₹1,100.00, +₹100.00 (+10.0%)"))
        assertTrue(text.contains("price not found"))
        assertTrue(!text.contains("Total in $"))
    }
}
