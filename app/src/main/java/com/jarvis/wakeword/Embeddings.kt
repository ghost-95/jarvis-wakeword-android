package com.jarvis.wakeword

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Turns a sentence into numbers, so memories can be found by meaning. Uses the Gemini key. */
object Embeddings {

    fun on(context: Context) = Brain.prefs(context).getBoolean("meaning_search", false) &&
        Keys.has(context, "gemini") && Startup.online(context)

    /** Null when the service cannot be reached; word matching still works then. */
    fun of(context: Context, text: String): FloatArray? = runCatching {
        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 3000
            connection.readTimeout = 4000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", Keys.get(context, "gemini"))
            val body = JSONObject()
                .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text.take(2000)))))
                .put("outputDimensionality", 256)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            check(connection.responseCode == 200)
            val values = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                .getJSONObject("embedding").getJSONArray("values")
            FloatArray(values.length()) { values.getDouble(it).toFloat() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
