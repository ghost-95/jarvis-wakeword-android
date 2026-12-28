package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Uploads original attachments to Gemini Files API.
 * The provider controls its own file-size, format, and retention limits.
 */
object GeminiFileUpload {

    private fun mimeFor(file: File, supplied: String): String {
        if (supplied.isNotBlank() && supplied != "application/octet-stream") {
            return supplied
        }
        return when (file.extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mpeg", "mpg" -> "video/mpeg"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "txt", "log" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            "md" -> "text/markdown"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
    }

    private fun error(connection: HttpURLConnection, code: Int): String {
        val stream = if (code >= 400) connection.errorStream else connection.inputStream
        val detail = runCatching {
            stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }.getOrDefault("")
        return "Gemini file upload failed (HTTP $code). " +
            detail.take(700).ifBlank { "The provider rejected this file or format." }
    }

    /** Files already sent, so a follow-up question does not upload them again. Gemini keeps them two days. */
    private val sent = mutableMapOf<String, Pair<Long, JSONObject>>()

    @Synchronized
    fun upload(context: Context, file: File, suppliedMime: String, apiKey: String): JSONObject {
        val id = "${file.absolutePath}|${file.length()}|${apiKey.hashCode()}"
        sent[id]?.let { if (System.currentTimeMillis() - it.first < 40 * 3_600_000L) return it.second }
        return send(context, file, suppliedMime, apiKey).also { sent[id] = System.currentTimeMillis() to it }
    }

    private fun send(
        context: Context,
        file: File,
        suppliedMime: String,
        apiKey: String
    ): JSONObject {
        require(file.exists() && file.isFile && file.length() > 0L) {
            "The attached file is missing or empty."
        }
        require(apiKey.isNotBlank()) { "Add your Gemini API key in JARVIS Settings." }

        val mime = mimeFor(file, suppliedMime)

        // Start a resumable upload session.
        val start = URL("https://generativelanguage.googleapis.com/upload/v1beta/files")
            .openConnection() as HttpURLConnection

        val uploadUrl: String
        try {
            start.requestMethod = "POST"
            start.connectTimeout = 30000
            start.readTimeout = 60000
            start.doOutput = true
            start.setRequestProperty("x-goog-api-key", apiKey)
            start.setRequestProperty("Content-Type", "application/json")
            start.setRequestProperty("X-Goog-Upload-Protocol", "resumable")
            start.setRequestProperty("X-Goog-Upload-Command", "start")
            start.setRequestProperty("X-Goog-Upload-Header-Content-Length", file.length().toString())
            start.setRequestProperty("X-Goog-Upload-Header-Content-Type", mime)

            val metadata = JSONObject().put(
                "file",
                JSONObject().put("display_name", file.name)
            )
            start.outputStream.use { it.write(metadata.toString().toByteArray(Charsets.UTF_8)) }

            val code = start.responseCode
            if (code !in 200..299) throw Exception(error(start, code))
            uploadUrl = start.getHeaderField("X-Goog-Upload-URL")
                ?: throw Exception("Gemini did not return an upload URL.")
        } finally {
            start.disconnect()
        }

        // Stream the original file; do not load a potentially large video into RAM.
        val upload = URL(uploadUrl).openConnection() as HttpURLConnection
        val uploaded: JSONObject
        try {
            upload.requestMethod = "POST"
            upload.connectTimeout = 60000
            upload.readTimeout = 180000
            upload.doOutput = true
            upload.setRequestProperty("Content-Type", mime)
            upload.setRequestProperty("X-Goog-Upload-Offset", "0")
            upload.setRequestProperty("X-Goog-Upload-Command", "upload, finalize")
            upload.setFixedLengthStreamingMode(file.length())

            file.inputStream().buffered(64 * 1024).use { input ->
                upload.outputStream.buffered(64 * 1024).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }

            val code = upload.responseCode
            if (code !in 200..299) throw Exception(error(upload, code))
            val response = JSONObject(upload.inputStream.bufferedReader().use { it.readText() })
            uploaded = response.optJSONObject("file") ?: response
        } finally {
            upload.disconnect()
        }

        val name = uploaded.optString("name")
        if (name.isBlank()) {
            throw Exception("Gemini accepted the upload but returned an unexpected response: ${uploaded.toString().take(500)}")
        }

        // Wait until Gemini has finished processing videos and other asynchronous media.
        var current = uploaded
        repeat(90) {
            val state = current.optString("state")
            if (state.isBlank() || state == "ACTIVE") return current
            if (state == "FAILED") {
                throw Exception("Gemini could not process ${file.name}. The file remains safely stored on this phone.")
            }
            Thread.sleep(2000)

            val check = URL(
                "https://generativelanguage.googleapis.com/v1beta/$name"
            ).openConnection() as HttpURLConnection

            try {
                check.requestMethod = "GET"
                check.connectTimeout = 30000
                check.readTimeout = 60000
                check.setRequestProperty("x-goog-api-key", apiKey)
                val code = check.responseCode
                if (code !in 200..299) throw Exception(error(check, code))
                val response = JSONObject(check.inputStream.bufferedReader().use { it.readText() })
                current = response.optJSONObject("file") ?: response
            } finally {
                check.disconnect()
            }
        }

        throw Exception("Gemini is still processing ${file.name}. Please try again shortly.")
    }
}
