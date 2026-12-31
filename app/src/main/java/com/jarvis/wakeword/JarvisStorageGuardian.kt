package com.jarvis.wakeword

import android.content.Context
import android.os.StatFs
import android.widget.Toast
import android.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.text.DecimalFormat

/**
 * Storage Guardian:
 * - Uses all available app storage; imposes no storage quota.
 * - Never deletes files, chats, or memories automatically.
 * - Separates low-priority items for manual review.
 * - Requests approval before saving important content to Memory.
 */
object JarvisStorageGuardian {
    private const val PREFS = "jarvis_storage_guardian"
    private const val PENDING = "pending_approval"
    private const val LAST_LEVEL = "last_warning_level"

    private fun reviewFolder(context: Context) =
        File(context.filesDir, "jarvis_review_later").apply { mkdirs() }

    private fun appendReview(context: Context, type: String, name: String, content: String) {
        val file = File(reviewFolder(context), "review.jsonl")
        synchronized(this) {
            FileWriter(file, true).buffered().use {
                it.append(
                    JSONObject()
                        .put("at", System.currentTimeMillis())
                        .put("type", type)
                        .put("name", name)
                        .put("content", content)
                        .toString()
                )
                it.newLine()
            }

            // Keep the review file bounded without touching permanent memories.
            if (file.length() > 256L * 1024L) {
                // Also repairs records an earlier version joined with a typed "\\n"
                val tail = file.readText().replace("}\\n{", "}\n{")
                    .lineSequence().filter { it.isNotBlank() }.toList().takeLast(100)
                val temp = File(file.parentFile, "review.part")
                temp.writeText(tail.joinToString("\n", postfix = "\n"))
                if (!temp.renameTo(file)) {
                    file.writeText(tail.joinToString("\n", postfix = "\n"))
                    temp.delete()
                }
            }
        }
    }

    private fun classify(text: String): Int {
        val s = text.lowercase()
        val low = listOf(
            "hello", "hi jarvis", "hey jarvis", "thanks",
            "thank you", "okay", "ok", "good morning",
            "good night", "how are you", "bye"
        )
        if (s.length < 35 || low.any { s.trim() == it }) return 0

        val important = listOf(
            "remember", "don't forget", "do not forget", "save this",
            "keep this", "from now on", "always", "important",
            "my preference", "my goal", "deadline", "project decision",
            "roadmap", "requirement", "permanent"
        )
        if (important.any { s.contains(it) }) return 2
        return 1
    }

    private fun enqueue(context: Context, type: String, content: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val queue = runCatching {
            JSONArray(prefs.getString(PENDING, "[]"))
        }.getOrDefault(JSONArray())

        queue.put(
            JSONObject()
                .put("type", type)
                .put("content", content.take(3000))
        )
        while (queue.length() > 20) queue.remove(0)
        prefs.edit().putString(PENDING, queue.toString()).apply()
    }

    fun observeChat(context: Context, line: String) {
        if (!line.startsWith("YOU: ")) return
        val content = line.removePrefix("YOU: ").trim()
        if (content.isBlank()) return

        when (classify(content)) {
            0 -> appendReview(context, "chat-low-priority", "Conversation", content)
            2 -> enqueue(context, "chat", content)
            else -> Unit
        }
    }

    fun observeFile(context: Context, file: File, size: Long) {
        val name = file.name
        val lower = name.lowercase()
        val important = listOf(
            "project", "contract", "resume", "cv", "invoice",
            "source", "backup", "report", "design", "plan"
        ).any { lower.contains(it) }

        val low = listOf(
            "temp", "tmp", "cache", "thumbnail", "duplicate"
        ).any { lower.contains(it) }

        val description = "File: $name\nSize: $size bytes\nStored at: ${file.absolutePath}"
        when {
            important -> enqueue(context, "file", description)
            low -> appendReview(context, "file-low-priority", name, description)
        }
    }

    private data class Space(
        val free: Long,
        val total: Long,
        val percent: Int
    )

    private fun space(context: Context): Space {
        val stat = StatFs(context.filesDir.absolutePath)
        val free = stat.availableBytes
        val total = stat.totalBytes.coerceAtLeast(1L)
        return Space(free, total, ((free * 100.0) / total).toInt())
    }

    private fun warningLevel(s: Space): Int = when {
        s.percent <= 5 || s.free <= 512L * 1024 * 1024 -> 3
        s.percent <= 10 || s.free <= 1024L * 1024 * 1024 -> 2
        s.percent <= 15 || s.free <= 2L * 1024 * 1024 * 1024 -> 1
        else -> 0
    }

    private fun human(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return "${DecimalFormat("0.##").format(gb)} GB"
    }

    private fun showStorageWarning(context: Context) {
        val s = runCatching { space(context) }.getOrNull() ?: return
        val level = warningLevel(s)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getInt(LAST_LEVEL, 0)

        if (level == 0) {
            if (previous != 0) prefs.edit().putInt(LAST_LEVEL, 0).apply()
            return
        }
        if (level <= previous) return

        prefs.edit().putInt(LAST_LEVEL, level).apply()
        val message = when (level) {
            3 -> "CRITICAL STORAGE: ${human(s.free)} free (${s.percent}%). Review storage now."
            2 -> "LOW STORAGE: ${human(s.free)} free (${s.percent}%)."
            else -> "Storage warning: ${human(s.free)} free (${s.percent}%)."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    private fun showApproval(context: android.app.Activity) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val queue = runCatching {
            JSONArray(prefs.getString(PENDING, "[]"))
        }.getOrDefault(JSONArray())

        if (queue.length() == 0 || context.isFinishing || context.isDestroyed) return

        val item = queue.optJSONObject(0) ?: run {
            queue.remove(0)
            prefs.edit().putString(PENDING, queue.toString()).apply()
            return
        }

        val type = item.optString("type", "item")
        val content = item.optString("content", "")
        val title = if (type == "file") "Important file detected" else "Important conversation detected"

        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(
                "Would you like to save this item in JARVIS permanent memory?\n\n" +
                content.take(1800) +
                "\n\nNothing will be saved unless you approve."
            )
            .setPositiveButton("Save to memory") { _, _ ->
                val saved = runCatching {
                    Memory.get(context).remember(content)
                }.getOrDefault(false)

                Toast.makeText(
                    context,
                    if (saved) "Saved to permanent memory." else "Memory could not save this item.",
                    Toast.LENGTH_LONG
                ).show()
                removeFirst(context)
            }
            .setNegativeButton("Later") { _, _ ->
                removeFirst(context)
                appendReview(context, type, "Approval deferred", content)
            }
            .setNeutralButton("Keep in review") { _, _ ->
                removeFirst(context)
                appendReview(context, type, "Manual review", content)
            }
            .setOnCancelListener {
                // Closing the dialog leaves the item queued for the next visit.
            }
            .show()
    }

    private fun removeFirst(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val queue = runCatching {
            JSONArray(prefs.getString(PENDING, "[]"))
        }.getOrDefault(JSONArray())
        if (queue.length() > 0) queue.remove(0)
        prefs.edit().putString(PENDING, queue.toString()).apply()
    }

    fun onAppVisible(context: android.app.Activity) {
        showStorageWarning(context)
        showApproval(context)
    }

    fun reviewFolderPath(context: Context): String =
        reviewFolder(context).absolutePath

    fun reviewItemCount(context: Context): Int {
        val file = File(reviewFolder(context), "review.jsonl")
        return runCatching {
            if (!file.exists()) 0 else file.useLines { it.count() }
        }.getOrDefault(0)
    }
}
