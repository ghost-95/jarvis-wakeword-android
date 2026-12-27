package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.io.FileWriter

object JarvisArchive {
    private fun folder(context: Context) =
        File(context.filesDir, "conversation_archive").apply { mkdirs() }

    @Synchronized
    fun append(context: Context, line: String) {
        val month = java.text.SimpleDateFormat(
            "yyyy-MM", java.util.Locale.US
        ).format(java.util.Date())

        val file = File(folder(context), "$month.jsonl")
        FileWriter(file, true).buffered().use {
            it.append(
                JSONObject()
                    .put("at", System.currentTimeMillis())
                    .put("line", line)
                    .toString()
            )
            it.newLine()
        }
    }

    @Synchronized
    fun search(
        context: Context,
        query: String,
        maxChars: Int = 12000
    ): String {
        val terms = Regex("[\\p{L}\\p{N}]{3,}")
            .findAll(query.lowercase())
            .map { it.value }
            .toSet()

        if (terms.isEmpty()) return ""

        data class Hit(val at: Long, val score: Int, val line: String)

        val hits = mutableListOf<Hit>()
        val files = folder(context).listFiles()
            ?.filter { it.isFile && it.extension == "jsonl" }
            ?.sortedByDescending { it.name }
            ?: emptyList()

        for (file in files) {
            try {
                BufferedReader(FileReader(file)).use { reader ->
                    while (true) {
                        val raw = reader.readLine() ?: break
                        val obj = runCatching {
                            JSONObject(raw)
                        }.getOrNull() ?: continue

                        val line = obj.optString("line")
                        val lower = line.lowercase()
                        val score = terms.count { lower.contains(it) }

                        if (score > 0) {
                            hits.add(Hit(obj.optLong("at"), score, line))
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore damaged archive entries.
            }
        }

        val selected = hits
            .sortedWith(
                compareByDescending<Hit> { it.score }
                    .thenByDescending { it.at }
            )
            .take(12)
            .sortedBy { it.at }

        val output = StringBuilder()
        for (hit in selected) {
            val entry = hit.line.take(1800) + "\n"
            if (output.length + entry.length > maxChars) break
            output.append(entry)
        }

        return output.toString().trim()
    }

    fun count(context: Context): Long {
        return folder(context).listFiles()
            ?.filter { it.isFile && it.extension == "jsonl" }
            ?.sumOf { file ->
                runCatching {
                    file.useLines { it.count().toLong() }
                }.getOrDefault(0L)
            } ?: 0L
    }
}
