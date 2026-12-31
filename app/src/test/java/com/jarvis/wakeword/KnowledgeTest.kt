package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeTest {

    @Test
    fun newerFactHasTheSameSubject() {
        assertEquals(Knowledge.subject("my city is Pune"), Knowledge.subject("My city is now Delhi"))
        assertNull(Knowledge.subject("I like tea"))
    }

    @Test
    fun onlyPlainSafeStatementsArePickedUp() {
        assertEquals(listOf("my city is Pune"), Knowledge.extract("my city is Pune. what is the time?"))
        assertTrue(Knowledge.extract("my ATM pin is 4321").isEmpty())
        assertTrue(Knowledge.extract("my password is hello").isEmpty())
        assertTrue(Knowledge.extract("set an alarm").isEmpty())
    }

    @Test
    fun similarityAndImportance() {
        assertEquals(1.0, Knowledge.similarity(floatArrayOf(1f, 2f), floatArrayOf(2f, 4f)), 0.001)
        assertEquals(3, Knowledge.importance("Project A deadline: Friday"))
    }

    @Test
    fun projectDeadlineIsRead() {
        assertEquals("Jarvis" to "deadline: Friday", Notes.add("project Jarvis deadline: Friday"))
    }

    @Test
    fun unrelatedMemoriesAreLeftOut() {
        assertEquals(listOf("my car is red"), Recall.matches("car colour", listOf("my car is red", "tea"), emptySet(), 5))
    }
}
