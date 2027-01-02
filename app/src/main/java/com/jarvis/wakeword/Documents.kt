package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File

/** A new document waits inside the app until you say what to do with it. */
object Documents {
    private var waiting: kotlin.Pair<File, DocumentText.Format>? = null

    @Volatile private var ask = false

    fun pending(): String? = waiting?.first?.takeIf { it.isFile }?.name

    /** True once after a document is made, so the screen shows the choices one time. */
    fun takeAsk() = ask.also { ask = false }

    fun make(context: Context, text: String?, format: DocumentText.Format = DocumentText.Format.PDF): String {
        val content = (text ?: Brain.log.lastOrNull { it.startsWith("JARVIS: ") }
            ?.removePrefix("JARVIS: ")?.substringBefore('\u0002'))
            ?.takeIf { it.isNotBlank() } ?: return "There is nothing to put in a document yet."
        val folder = File(context.cacheDir, "documents").apply { mkdirs() }
        val file = File(folder, "jarvis-${System.currentTimeMillis()}.${format.ext}")
        val title = content.lineSequence().first { it.isNotBlank() }.trim('#', '*', ' ').take(80)
        when (format) {
            DocumentText.Format.PDF -> pdf(content, file)
            DocumentText.Format.WORD -> file.writeBytes(DocumentText.docx(content))
            DocumentText.Format.HTML -> file.writeText(DocumentText.html(title, content))
            DocumentText.Format.CSV -> file.writeText(DocumentText.csv(content))
            else -> file.writeText(content)
        }
        waiting = file to format
        ask = true
        return "Your ${format.label} is ready. It is not saved to your phone yet. Say: open it, share it, save it or discard it."
    }

    internal fun pdf(content: String, file: File) {
        val document = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        val lines = content.split("\n").flatMap { paragraph ->
            if (paragraph.isEmpty()) listOf("") else buildList {
                var rest = paragraph
                while (rest.isNotEmpty()) {
                    var count = paint.breakText(rest, true, 515f, null).coerceAtLeast(1)
                    val space = rest.lastIndexOf(' ', count - 1)
                    if (count < rest.length && space > 0) count = space + 1
                    add(rest.take(count))
                    rest = rest.drop(count)
                }
            }
        }
        lines.chunked(44).forEachIndexed { number, chunk ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number + 1).create())
            chunk.forEachIndexed { i, line -> page.canvas.drawText(line, 40f, 60f + i * 17, paint) }
            document.finishPage(page)
        }
        file.outputStream().use { document.writeTo(it) }
        document.close()
    }

    fun act(context: Context, choice: DocumentText.Choice): String {
        val (file, format) = waiting?.takeIf { it.first.isFile } ?: return "There is no document waiting."
        return when (choice) {
            DocumentText.Choice.SAVE -> {
                val saved = Extras.download(context, file.name, format.mime) { out -> file.inputStream().use { it.copyTo(out) } }
                if (saved) "Saved ${file.name} in Downloads." else "I could not save it."
            }
            DocumentText.Choice.DISCARD -> {
                file.delete()
                waiting = null
                "Discarded. Nothing was saved."
            }
            else -> runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.documents", file)
                val intent = if (choice == DocumentText.Choice.OPEN)
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, format.mime)
                else Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    "Share document"
                )
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
                if (choice == DocumentText.Choice.OPEN) "Opening it." else "Choose where to share it."
            }.getOrElse { "No app on this phone could do that. You can say: save it." }
        }
    }
}
