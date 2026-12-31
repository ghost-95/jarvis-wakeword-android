package com.jarvis.wakeword

import kotlin.math.ln

/** Picks the saved memories that best fit a message. Rare words count for more. Plain Kotlin. */
object Recall {

    fun stem(word: String): String {
        val single = when {
            word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
            word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
            else -> word
        }
        return when {
            single.length > 5 && single.endsWith("ing") -> single.dropLast(3)
            single.length > 4 && single.endsWith("ed") -> single.dropLast(2)
            else -> single
        }
    }

    fun words(text: String, ignored: Set<String>): Set<String> =
        text.lowercase()
            .split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.length >= 3 && it !in ignored }
            .map { stem(it) }
            .toSet()

    /** Only the memories that share words with the message, best first. */
    fun matches(message: String, memories: List<String>, ignored: Set<String>, limit: Int): List<String> {
        val wanted = words(message, ignored)
        val sets = memories.map { words(it, ignored) }
        val weight = wanted.associateWith { word ->
            ln(1.0 + memories.size.toDouble() / (1 + sets.count { word in it }))
        }
        return memories.indices
            .map { i -> i to wanted.sumOf { if (it in sets[i]) weight.getValue(it) else 0.0 } }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { memories[it.first] }
    }

    /** [memories] are newest first. Matches come first, then the newest ones fill the rest. */
    fun pick(message: String, memories: List<String>, ignored: Set<String>, limit: Int): List<String> =
        (matches(message, memories, ignored, limit / 2) + memories).distinct().take(limit)
}
