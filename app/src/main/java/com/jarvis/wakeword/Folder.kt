package com.jarvis.wakeword

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.net.HttpURLConnection
import java.net.URL

/** Files in the one folder the user shares, and image generation. */
object Folder {

    private fun tree(context: Context): Uri? =
        Brain.prefs(context).getString("folder", null)?.let { Uri.parse(it) }

    /** Name and address of each file directly inside the shared folder. */
    private fun files(context: Context): List<Pair<String, Uri>>? {
        val root = tree(context) ?: return null
        return runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(
                root, DocumentsContract.getTreeDocumentId(root)
            )
            val found = mutableListOf<Pair<String, Uri>>()
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null
            )?.use {
                while (it.moveToNext()) {
                    found.add(it.getString(0) to
                        DocumentsContract.buildDocumentUriUsingTree(root, it.getString(1)))
                }
            }
            found
        }.getOrNull()
    }

    fun list(context: Context): String {
        val all = files(context) ?: return "First say: allow folder."
        return if (all.isEmpty()) "That folder is empty."
            else "${all.size} items:\n" + all.take(30).joinToString("\n") { "• ${it.first}" }
    }

    fun find(context: Context, name: String): Uri? {
        val all = files(context) ?: return null
        return (all.firstOrNull { it.first.equals(name, true) }
            ?: all.firstOrNull { it.first.contains(name, true) })?.second
    }

    /** Free and keyless, from Pollinations. The description is sent to that service. */
    fun picture(context: Context, wanted: String): String {
        if (Build.VERSION.SDK_INT < 29) return "This needs Android 10 or newer."
        val subject = wanted.trim().trimEnd('.', '!', '?').replace(
            Regex("^(please )?(generate|create|make|draw) (an? )?(image|picture) (of )?", RegexOption.IGNORE_CASE), ""
        ).take(500)
        return runCatching {
            val bytes: ByteArray
            val type: String
            if (Providers.imageReady(context)) {
                bytes = Providers.image(context, subject)
                type = "image/jpeg"
            } else {
                val connection = URL(
                    "https://image.pollinations.ai/prompt/${Uri.encode(subject)}?width=1024&height=1024&safe=true"
                ).openConnection() as HttpURLConnection
                connection.connectTimeout = 30000
                connection.readTimeout = 120000
                val code = connection.responseCode
                type = connection.contentType.orEmpty().substringBefore(';')
                if (code != 200 || !type.startsWith("image/")) {
                    return "The free image service is busy or has changed (error $code). Try again shortly."
                }
                bytes = connection.inputStream.use { it.readBytes() }
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,
                    "jarvis-art-${System.currentTimeMillis()}.${if ("png" in type) "png" else "jpg"}")
                put(MediaStore.Images.Media.MIME_TYPE, type)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
            val uri = context.contentResolver
                .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return "I could not save the image."
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            if (ChatActivity.visible) runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
                Brain.handsOff = true
            }
            "Image saved in Pictures."
        }.getOrElse { "Image generation failed: ${it.message}" }
    }
}
