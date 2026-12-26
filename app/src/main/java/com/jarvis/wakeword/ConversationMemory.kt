package com.jarvis.wakeword

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ConversationMemory(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_chat_memory", Context.MODE_PRIVATE)
    private val key = "history_json"
    private val maxTurns = 20

    fun load(): JSONArray {
        val raw = prefs.getString(key, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    fun addUserMessage(text: String, imageBase64: String? = null, mimeType: String = "image/jpeg") {
        val history = load()
        val parts = JSONArray()
        if (!imageBase64.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", mimeType).put("data", imageBase64)
                )
            )
        }
        parts.put(JSONObject().put("text", text))
        history.put(JSONObject().put("role", "user").put("parts", parts))
        save(trim(history))
    }

    fun addModelReply(reply: String) {
        val history = load()
        val parts = JSONArray().put(JSONObject().put("text", reply))
        history.put(JSONObject().put("role", "model").put("parts", parts))
        save(trim(history))
    }

    fun buildRequestBody(systemInstruction: String): JSONObject {
        return JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
            .put("contents", load())
    }

    fun clear() {
        prefs.edit().remove(key).apply()
    }

    private fun trim(arr: JSONArray): JSONArray {
        if (arr.length() <= maxTurns) return arr
        val trimmed = JSONArray()
        for (i in (arr.length() - maxTurns) until arr.length()) {
            trimmed.put(arr.get(i))
        }
        return trimmed
    }

    private fun save(arr: JSONArray) {
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
