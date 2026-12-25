package com.jarvis.wakeword

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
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

    /** Needs a Gemini key with billing turned on. */
    fun picture(context: Context, wanted: String): String {
        val key = Brain.prefs(context).getString("gemini", "").orEmpty()
        if (key.isBlank()) return "Please add your Gemini API key in Settings."
        if (Build.VERSION.SDK_INT < 29) return "This needs Android 10 or newer."
        return runCatching {
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts",
                    JSONArray().put(JSONObject().put("text", "Create an image: $wanted")))))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
            val connection = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                    "gemini-nano-banana-2.1:generateContent"
            ).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 30000
            connection.readTimeout = 120000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", key)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            if (code == 429 || code == 403) {
                return "Image generation is not on the free tier. Turn on billing for your Gemini key."
            }
            if (code != 200) return "Image generation failed (error $code)."
            val reply = connection.inputStream.bufferedReader().use { it.readText() }
            val parts = JSONObject(reply).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val image = (0 until parts.length()).firstNotNullOfOrNull {
                parts.getJSONObject(it).optJSONObject("inlineData")
            } ?: return "No image came back. Try describing it differently."
            val type = image.optString("mimeType", "image/png")
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,
                    "jarvis-art-${System.currentTimeMillis()}.${if ("jpeg" in type) "jpg" else "png"}")
                put(MediaStore.Images.Media.MIME_TYPE, type)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
            val uri = context.contentResolver
                .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return "I could not save the image."
            context.contentResolver.openOutputStream(uri)
                ?.use { it.write(Base64.decode(image.getString("data"), Base64.DEFAULT)) }
            "Image saved in Pictures."
        }.getOrElse { "Image generation failed: ${it.message}" }
    }
}
