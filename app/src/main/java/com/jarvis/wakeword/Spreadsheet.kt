package com.jarvis.wakeword

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Reads the cells of an Excel (.xlsx) file as CSV text. Plain Kotlin, no library. */
object Spreadsheet {

    private const val LIMIT = 4 * 1024 * 1024

    private fun entry(zip: ZipInputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            // A small file can unpack into a huge one, so reading stops at the limit
            require(out.size() + count <= LIMIT) { "The spreadsheet is too large." }
            out.write(buffer, 0, count)
        }
        return out.toString("UTF-8")
    }

    private fun plain(xml: String) = xml.replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private val TEXT = Regex("<t(?: [^>]*)?>([^<]*)</t>")
    private val ITEM = Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<row\\b[^>]*?(?:/>|>(.*?)</row>)", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val VALUE = Regex("<v>([^<]*)</v>")

    private fun column(reference: String): Int =
        reference.takeWhile { it in 'A'..'Z' }.fold(0) { total, letter -> total * 26 + (letter - 'A' + 1) } - 1

    private fun quoted(value: String): String {
        val one = value.replace("\r", " ").replace("\n", " ").replace("\"", "'")
        return if (',' in one) "\"$one\"" else one
    }

    /** Every sheet, in order, as CSV lines. */
    fun csv(input: InputStream): String {
        var shared = emptyList<String>()
        val sheets = sortedMapOf<Int, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                if (name == "xl/sharedStrings.xml") {
                    shared = ITEM.findAll(entry(zip)).map { item ->
                        plain(TEXT.findAll(item.groupValues[1]).joinToString("") { it.groupValues[1] })
                    }.toList()
                } else {
                    Regex("^xl/worksheets/sheet(\\d+)\\.xml$").find(name)?.let {
                        sheets[it.groupValues[1].toInt()] = entry(zip)
                    }
                }
            }
        }
        val out = StringBuilder()
        sheets.values.forEach { sheet ->
            ROW.findAll(sheet).forEach { row ->
                val cells = mutableListOf<String>()
                CELL.findAll(row.groupValues[1]).forEach { cell ->
                    val attributes = cell.groupValues[1]
                    val body = cell.groupValues[2]
                    val at = Regex("\\br=\"([A-Z]+)").find(attributes)?.groupValues?.get(1)
                        ?.let { column(it) } ?: cells.size
                    val type = Regex("\\bt=\"(\\w+)\"").find(attributes)?.groupValues?.get(1)
                    val raw = VALUE.find(body)?.groupValues?.get(1)
                    val value = when (type) {
                        "s" -> raw?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                        "inlineStr" -> plain(TEXT.findAll(body).joinToString("") { it.groupValues[1] })
                        else -> plain(raw.orEmpty())
                    }
                    if (at in 0..200) {
                        while (cells.size < at) cells.add("")
                        cells.add(quoted(value))
                    }
                }
                out.append(cells.joinToString(",")).append('\n')
            }
        }
        return out.toString()
    }
}
