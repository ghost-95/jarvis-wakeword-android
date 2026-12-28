package com.jarvis.wakeword

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Turns a chosen file or photo into something the brain can read. Call on a worker thread. */
object Attach {

    /** Shrinks large pictures so they upload quickly, keeping them upright. */
    private fun shrink(context: Context, uri: Uri): ByteArray {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 1600) {
                decoder.setTargetSize(
                    info.size.width * 1600 / largest, info.size.height * 1600 / largest
                )
            }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    /** Reads an image, PDF or text file of up to 4 MB. Throws with a readable reason. */
    fun read(context: Context, uri: Uri): Attachment {
        var name = "file"

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
            }
        }

        val mime = context.contentResolver.getType(uri)
            ?: "application/octet-stream"

        val stored = JarvisFileVault.stage(
            context.applicationContext,
            uri,
            name
        )

        val staged = stored.file

        if (JarvisFileVault.isText(mime, name)) {
            val preview = JarvisFileVault.textPreview(staged)

            val note = if (
                stored.size > preview.toByteArray(Charsets.UTF_8).size
            ) {
                "\n\n[Preview only. The complete original is stored locally. " +
                    "AI context limits may prevent analysing the entire file.]"
            } else ""

            return Attachment(
                name,
                mime,
                null,
                preview + note,
                staged.absolutePath,
                stored.size
            )
        }

        if (
            (mime.startsWith("image/") || mime == "application/pdf") &&
            stored.size <= 4L * 1024L * 1024L
        ) {
            val payload = if (
                mime.startsWith("image/") &&
                android.os.Build.VERSION.SDK_INT >= 28
            ) {
                Base64.encodeToString(
                    shrink(context, uri),
                    Base64.NO_WRAP
                )
            } else {
                Base64.encodeToString(
                    staged.readBytes(),
                    Base64.NO_WRAP
                )
            }

            return Attachment(
                name,
                mime,
                payload,
                null,
                staged.absolutePath,
                stored.size
            )
        }

        // Gemini can watch, hear and read these, so the original is uploaded when asked
        if (listOf("video/", "audio/", "image/").any { mime.startsWith(it) } || mime == "application/pdf") {
            return Attachment(name, mime, null, null, staged.absolutePath, stored.size)
        }

        val detail =
            "The complete file is stored in JARVIS File Vault. " +
            "Name: $name. Type: $mime. Size: ${stored.size} bytes. " +
            "SHA-256: ${stored.sha256}. " +
            "The current AI upload integration cannot analyse this large " +
            "type of file."

        return Attachment(
            name,
            mime,
            null,
            detail,
            staged.absolutePath,
            stored.size
        )
    }
}
