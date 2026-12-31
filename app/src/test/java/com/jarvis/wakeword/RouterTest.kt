package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterTest {

    private val all = setOf("gemini", "groq", "openrouter")

    @Test
    fun requestsAreSorted() {
        assertEquals(Router.Target.FAST, Router.target("what is your name"))
        assertEquals(Router.Target.ADVANCED, Router.target("compare these two phones"))
        assertEquals(Router.Target.ADVANCED, Router.target("hi", files = true))
        assertEquals(Router.Target.RESEARCH, Router.target("score", live = true))
        assertEquals(Router.Target.LOCAL, Router.target("compare", offline = true))
        assertEquals(Router.Target.FAST, Router.target("compare", quick = true))
    }

    @Test
    fun hardWorkGoesToGeminiAndChosenServiceIsKept() {
        assertEquals("gemini", Router.order("auto", Router.Target.ADVANCED, all, now = 0).first())
        assertEquals(listOf("groq"), Router.order("groq", Router.Target.ADVANCED, all, now = 0))
    }

    @Test
    fun repeatedFailuresRestLonger() {
        Health.failed("beta", "error 503", now = 0)
        Health.failed("beta", "error 503", now = 0)
        assertTrue(Health.resting("beta", now = 45_000))
        Health.worked("beta", 900)
        assertTrue(!Health.resting("beta", now = 1))
        assertEquals(900L, Health.speed("beta"))
    }

    @Test
    fun causesAreNamed() {
        assertEquals(Failure.Cause.INTERNET, Failure.cause(java.net.UnknownHostException("x")))
        assertEquals(Failure.Cause.LIMIT, Failure.cause(Exception("error 429")))
        assertEquals(Failure.Cause.KEY, Failure.cause(Exception("The server returned error 401.")))
        assertEquals(Failure.Cause.SERVICE.advice, Failure.advice(listOf(Failure.Cause.APP, Failure.Cause.SERVICE)))
    }
}
