package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Tries each service for real and says what passed. Never prints a key. */
object SelfTest {

    private fun code(address: String, body: String? = null): Int {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 7000
            connection.readTimeout = 10000
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    /** Call from a background thread. The search check uses one Tavily credit. */
    fun run(context: Context): String {
        val lines = ArrayList<String>()
        var failed = 0
        fun line(name: String, level: Int, note: String) {
            val mark = when (level) {
                Startup.OK -> "PASS"
                Startup.LIMITED -> "CHECK"
                else -> "FAIL".also { failed++ }
            }
            lines.add("$mark  $name: $note")
        }
        fun attempt(name: String, work: () -> Pair<Boolean, String>) {
            runCatching(work)
                .onSuccess { line(name, if (it.first) Startup.OK else Startup.DOWN, it.second) }
                .onFailure { line(name, Startup.DOWN, "could not be reached") }
        }

        Startup.run(context).system.forEach { line(it.name, it.level, it.note) }

        attempt("Key storage") {
            val saved = Vault.put(context, "selftest", "ok")
            val good = saved && Vault.get(context, "selftest") == "ok"
            Vault.put(context, "selftest", "")
            good to if (good) "saves and reads back" else "cannot save keys"
        }
        attempt("Web search") {
            val key = Keys.get(context, "tavily")
            if (key.isBlank()) false to "no Tavily key saved"
            else {
                val body = JSONObject().put("api_key", key).put("query", "today").put("max_results", 1)
                val result = code("https://api.tavily.com/search", body.toString())
                (result == 200) to if (result == 200) "answered" else "refused ($result)"
            }
        }
        attempt("Weather service") {
            val result = code("https://api.open-meteo.com/v1/forecast?latitude=19&longitude=73&current=temperature_2m")
            (result == 200) to if (result == 200) "answered" else "error $result"
        }

        val top = if (failed == 0) "Self test finished: nothing failed." else "Self test finished: $failed failed."
        return "$top\n\n${lines.joinToString("\n")}\n\n" +
            "Please test by voice yourself: Hey JARVIS, interrupting, and with the screen off."
    }
}
