package com.jarvis.wakeword

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Short records kept on the phone, newest first. */
private object Records {
    private fun read(context: Context, key: String) =
        runCatching { JSONArray(Brain.prefs(context).getString(key, "[]")) }.getOrDefault(JSONArray())

    @Synchronized
    fun add(context: Context, key: String, text: String) {
        val old = read(context, key)
        val kept = JSONArray().put(JSONObject().put("t", text).put("at", System.currentTimeMillis()))
        for (i in 0 until minOf(old.length(), 29)) kept.put(old.get(i))
        Brain.prefs(context).edit().putString(key, kept.toString()).apply()
    }

    fun list(context: Context, key: String, count: Int): List<Pair<String, String>> {
        val all = read(context, key)
        val day = SimpleDateFormat("d MMM, h:mm a", Locale.US)
        return (0 until minOf(all.length(), count)).mapNotNull { all.optJSONObject(it) }
            .map { day.format(Date(it.optLong("at"))) to it.optString("t") }
    }
}

/** What JARVIS did that reached outside the chat. */
object ActionLog {
    fun add(context: Context, what: String) = Records.add(context, "action_log", Faults.scrub(what))

    fun report(context: Context): String = Records.list(context, "action_log", 15)
        .joinToString("\n") { "• ${it.first}: ${it.second}" }
        .ifEmpty { "No actions are logged yet." }
}

/** What failed, and what to do about it. */
object FaultLog {
    fun add(context: Context, area: String, message: String?) =
        Records.add(context, "fault_log", "$area|${Faults.scrub(message ?: "no message")}")

    fun report(context: Context): String {
        val parts = Records.list(context, "fault_log", 3).map { (time, entry) ->
            val area = entry.substringBefore('|')
            val message = entry.substringAfter('|')
            val (cause, fix) = Faults.explain(message)
            "$time, $area failed: $message\nLikely cause: $cause. $fix"
        }.toMutableList()
        val crash = Brain.prefs(context).getString("crash", "").orEmpty()
        if (crash.isNotBlank()) parts.add("Last app crash: ${Faults.scrub(crash.lineSequence().first())}")
        return parts.joinToString("\n\n").ifEmpty { "Nothing has failed that I know of." }
    }
}

/** Documents the user chose to keep, as text, so they can be asked about later. */
object Library {
    private const val MOST = 200_000
    private val FORGET = ToolRules.Spec("document.delete", "Delete a saved document", "name", "none",
        ToolRules.Risk.HIGH, 10)

    private fun folder(context: Context) = File(context.filesDir, "jarvis_library").apply { mkdirs() }

    fun files(context: Context): List<File> = folder(context).listFiles()?.filter { it.isFile }.orEmpty()

    private fun pdfText(file: File): String {
        if (Build.VERSION.SDK_INT < 35) return ""
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { source ->
            PdfRenderer(source).use { pdf ->
                val text = StringBuilder()
                var page = 0
                while (page < pdf.pageCount && text.length < MOST) {
                    pdf.openPage(page).use { open ->
                        open.textContents.forEach { text.appendLine(it.text) }
                    }
                    text.appendLine()
                    page++
                }
                text.toString().take(MOST)
            }
        }
    }

    private fun save(context: Context, file: Attachment): String {
        val path = file.localPath ?: return "I no longer have that file. Attach it again."
        val text = runCatching {
            when {
                file.mime == "application/pdf" -> pdfText(File(path))
                JarvisFileVault.isText(file.mime, file.name) -> JarvisFileVault.textPreview(File(path), MOST)
                else -> return "I can keep text files and PDFs only."
            }
        }.getOrElse { return "I could not read ${file.name}: ${it.message}" }
        if (text.isBlank()) return "I found no readable text in ${file.name}. Scanned pages cannot be kept yet."
        val name = file.name.replace(Regex("[\\\\/]"), "_").take(100)
        File(folder(context), "$name.txt").writeText(text)
        ActionLog.add(context, "Saved document $name on the phone")
        return "Saved $name. Ask me about it any time, or say: my documents."
    }

    fun handle(context: Context, message: String, file: Attachment?): String? {
        val said = message.trim().trimEnd('.', '!', '?')
        if (file != null)
            return if (said.matches(Regex("(?i)(please )?(save|keep) (this )?(document|file|pdf)"))) save(context, file)
            else null
        if (said.equals("my documents", true))
            return files(context).joinToString("\n") { "• ${it.name.removeSuffix(".txt")}" }
                .ifEmpty { "No documents are saved. Attach one and say: save this document." }
        val delete = Regex("(?i)^(approve )?delete document (.+)$").find(said) ?: return null
        val wanted = delete.groupValues[2]
        val found = files(context).filter { it.name.removeSuffix(".txt").contains(wanted, true) }
        if (found.size != 1)
            return if (found.isEmpty()) "No saved document matches \"$wanted\"."
            else "Several match. Use the full name: " + found.joinToString { it.name.removeSuffix(".txt") }
        val name = found[0].name.removeSuffix(".txt")
        if (!ToolRules.allowed(FORGET, name, delete.groupValues[1].isNotEmpty(), System.currentTimeMillis()))
            return "Delete the saved copy of $name? Say: approve delete document $name"
        return if (found[0].delete()) {
            ActionLog.add(context, "Deleted saved document $name")
            "Deleted $name."
        } else "I could not delete $name."
    }
}

/** Commands for the action log, the fault report and saved documents. */
object Care {
    fun handle(context: Context, message: String): String? {
        val said = message.trim().trimEnd('.', '!', '?').lowercase()
        return when (said) {
            "action log", "what did you do" -> ActionLog.report(context)
            "what went wrong", "why did it fail", "what failed" -> FaultLog.report(context)
            "hands free on", "hands-free on", "hands free mode" -> {
                Brain.prefs(context).edit().putBoolean("hands_free", true).putBoolean("follow_up", true).apply()
                "Hands-free is on. After each answer I keep listening. Say stop listening to end."
            }
            "hands free off", "hands-free off" -> {
                Brain.prefs(context).edit().putBoolean("hands_free", false).apply()
                "Hands-free is off."
            }
            else -> Regex("(?i)^address me as ([\\p{L} .']{1,30})$").find(message.trim().trimEnd('.', '!'))?.let {
                val name = it.groupValues[1].trim()
                Brain.prefs(context).edit().putString("address", name).apply()
                "Very well, $name."
            } ?: Library.handle(context, message, null)
        }
    }
}
