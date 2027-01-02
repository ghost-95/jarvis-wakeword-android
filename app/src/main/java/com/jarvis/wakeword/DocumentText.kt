package com.jarvis.wakeword

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Turning an answer or a file into other kinds of document. Plain Kotlin, so it can be tested. */
object DocumentText {

    enum class Format(val ext: String, val mime: String, val label: String) {
        PDF("pdf", "application/pdf", "PDF"),
        WORD("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word document"),
        TEXT("txt", "text/plain", "text file"),
        HTML("html", "text/html", "web page"),
        CSV("csv", "text/csv", "CSV table"),
        MARKDOWN("md", "text/markdown", "Markdown file")
    }

    private const val NAMES = "(pdf|word(?= (?:doc|document|file|format)\\b)|docx|html|web page|csv|spreadsheet|markdown|text file|txt)"

    private val WANTED = listOf(
        Regex("\\b(?:convert|turn|change|export|save)\\b.*\\b(?:to|into|as|in) (?:an? )?$NAMES\\b"),
        Regex("\\b(?:to|into) word$"),
        Regex("\\b(?:make|create|generate|export|save|give|prepare)(?: me)?(?: (?:an?|this|that|it|the))*(?: (?:detailed|full|new))? $NAMES\\b"),
        Regex("\\bsave (?:this |that |it )?(?:to|in) (?:my )?(?:phone )?as (?:an? )?$NAMES\\b")
    )

    /** The kind of document asked for, or null when the message is about something else. */
    fun wanted(message: String): Format? {
        val text = message.lowercase().trim().trimEnd('.', '!', '?')
        for (pattern in WANTED) {
            val found = pattern.find(text) ?: continue
            val name = found.groupValues.getOrElse(1) { "word" }
            return when (name) {
                "pdf" -> Format.PDF
                "word", "docx" -> Format.WORD
                "html", "web page" -> Format.HTML
                "csv", "spreadsheet" -> Format.CSV
                "markdown" -> Format.MARKDOWN
                else -> Format.TEXT
            }
        }
        return null
    }

    /** "a pdf about solar panels" gives "solar panels"; "a pdf of this" gives nothing. */
    fun topic(message: String): String? =
        Regex("\\b(?:pdf|word|docx|document|file|report|page)\\b(?: report| file| document)? (?:about|on|of|for) (.+)", RegexOption.IGNORE_CASE)
            .find(message)?.groupValues?.get(1)?.trim()?.trimEnd('.', '!', '?')
            ?.takeUnless { it.lowercase() in listOf("this", "that", "it", "the answer", "this file", "my phone") }

    enum class Choice { OPEN, SHARE, SAVE, DISCARD }

    /** What to do with a document that is waiting. */
    fun choice(message: String): Choice? {
        val found = Regex(
            "^(?:please )?(open|share|send|save|download|discard|delete|cancel)" +
                "(?: (?:it|this|that|the (?:pdf|file|document)))?(?: please)?$"
        ).find(message.lowercase().trim().trimEnd('.', '!')) ?: return null
        return when (found.groupValues[1]) {
            "open" -> Choice.OPEN
            "share", "send" -> Choice.SHARE
            "save", "download" -> Choice.SAVE
            else -> Choice.DISCARD
        }
    }

    /** The first web address in the message. */
    fun link(message: String): String? =
        Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE).find(message)?.value?.trimEnd('.', ',', ')', '!', '?')

    /** True when the message is mainly asking about a web page. */
    fun wantsReading(message: String): Boolean {
        val address = link(message) ?: return false
        if ("youtu" in address) return false
        val rest = message.replace(address, " ").trim()
        if (Regex("^(?:please )?(?:remember|note|save|yaad|open|play|send|share)\\b", RegexOption.IGNORE_CASE).containsMatchIn(rest)) return false
        return rest.isEmpty() || Regex("\\b(ana\\w*|tell|summar\\w*|explain|read|check|review|what|about|link|detail\\w*)\\b",
            RegexOption.IGNORE_CASE).containsMatchIn(rest)
    }

    /** A CSV keeps only table rows when the text holds a table, otherwise one line per row. */
    fun csv(text: String): String {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val table = lines.filter { it.startsWith("|") && it.endsWith("|") }
            .filterNot { row -> row.all { it in "|-: " } }
            .map { row -> row.trim('|').split("|").map { it.trim() } }
        val rows = table.ifEmpty { lines.map { listOf(it) } }
        return rows.joinToString("\n") { row -> row.joinToString(",") { cell(it) } }
    }

    // A cell that starts like a formula is kept as text, so a spreadsheet does not run it
    private fun cell(value: String): String {
        val safe = if (value.isNotEmpty() && value[0] in "=+@") "'$value" else value
        return if (safe.any { it == ',' || it == '"' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    private fun escape(text: String) = text.filter { it == '\t' || it >= ' ' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun html(title: String, text: String) =
        "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<title>${escape(title)}</title></head><body><h1>${escape(title)}</h1>\n" +
            text.lines().joinToString("\n") { if (it.isBlank()) "" else "<p>${escape(it)}</p>" } + "</body></html>"

    fun docx(text: String): ByteArray {
        val body = text.lines().joinToString("") {
            "<w:p><w:r><w:t xml:space=\"preserve\">${escape(it)}</w:t></w:r></w:p>"
        }
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val parts = listOf(
            "[Content_Types].xml" to head + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
            "_rels/.rels" to head + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/document.xml" to head + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body</w:body></w:document>"
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            parts.forEach { (name, xml) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
