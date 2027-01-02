package com.jarvis.wakeword

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.UUID

object JarvisFileVault {
    data class Stored(
        val file: File,
        val size: Long,
        val sha256: String
    )

    @Synchronized
    fun stage(
        context: Context,
        uri: Uri,
        originalName: String
    ): Stored {
        val dir = File(
            context.filesDir,
            "jarvis_file_vault"
        ).apply { mkdirs() }

        // These are private staged copies, not the user's original documents.
        // Remove only copies older than 30 days.
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        dir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }
            ?.forEach { runCatching { it.delete() } }

        val safe = originalName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(100)
            .ifBlank { "attachment" }

        val target = File(dir, "${UUID.randomUUID()}_$safe")

        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L

        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)

                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break

                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    total += read
                }
            }
        } ?: throw IllegalStateException(
            "Android could not open this file."
        )

        val hash = digest.digest()
            .joinToString("") { "%02x".format(it) }

        runCatching { JarvisStorageGuardian.observeFile(context, target, total) }
        return Stored(target, total, hash)
    }

    fun textPreview(
        file: File,
        maxChars: Int = 120000
    ): String {
        val output = StringBuilder()

        InputStreamReader(
            file.inputStream(),
            Charsets.UTF_8
        ).buffered().use { reader ->
            val buffer = CharArray(8192)

            while (output.length < maxChars) {
                val count = reader.read(
                    buffer,
                    0,
                    minOf(buffer.size, maxChars - output.length)
                )

                if (count < 0) break

                if ((0 until count).any {
                    buffer[it] == '\u0000'
                }) {
                    throw IllegalArgumentException(
                        "This is a binary file, not plain text."
                    )
                }

                output.append(buffer, 0, count)
            }
        }

        return output.toString()
    }

    fun isText(mime: String, name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()

        return mime.startsWith("text/") ||
            mime in setOf(
                "application/json",
                "application/xml",
                "application/javascript",
                "application/csv",
                "application/x-yaml"
            ) ||
            ext in setOf(
                "txt", "md", "csv", "json", "xml",
                "html", "htm", "css", "js", "kt",
                "java", "py", "sh", "yaml", "yml",
                "log", "sql", "gradle", "properties",
                "toml", "ini", "rtf", "patch", "diff", "kts", "c", "cpp", "h", "rs", "go", "swift", "php", "rb", "ts", "tsx", "jsx", "conf"
            )
    }
}
