package com.jarvis.wakeword

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Opens the best results and reads them, so answers do not rest on snippets alone. */
object PageReader {
    private const val MOST = 300_000

    private fun read(address: String, query: String, limit: Int = 1500): String {
        var url = URL(address)
        // Redirects are followed by hand, so each address is checked
        repeat(3) {
            if (url.protocol != "https" || !PageText.publicHost(url.host)) return ""
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                val code = connection.responseCode
                if (code in 300..399) {
                    url = URL(url, connection.getHeaderField("Location") ?: return "")
                    return@repeat
                }
                val type = connection.contentType.orEmpty()
                if (code != 200 || ("html" !in type && !type.startsWith("text/"))) return ""
                val html = StringBuilder()
                connection.inputStream.bufferedReader().use { input ->
                    val block = CharArray(8192)
                    val until = System.currentTimeMillis() + 4000
                    while (html.length < MOST && System.currentTimeMillis() < until) {
                        val count = input.read(block)
                        if (count < 0) break
                        html.append(block, 0, count)
                    }
                }
                return PageText.relevant(html.toString(), query, limit)
            } finally {
                connection.disconnect()
            }
        }
        return ""
    }

    /** The readable text of one link the user gave. */
    fun open(address: String): String =
        runCatching { read(address.replaceFirst("http://", "https://"), "", 20_000) }.getOrDefault("")

    /** Page text for up to three addresses, read at the same time. Missing ones are left out. */
    fun best(addresses: List<String>, query: String): Map<String, String> {
        if (addresses.isEmpty()) return emptyMap()
        val pool = Executors.newFixedThreadPool(3)
        return try {
            val wanted = addresses.take(3)
            val jobs = wanted.map { address -> Callable { runCatching { read(address, query) }.getOrDefault("") } }
            pool.invokeAll(jobs, 6, TimeUnit.SECONDS).mapIndexedNotNull { i, job ->
                val text = if (job.isCancelled) "" else job.get()
                if (text.length > 200) wanted[i] to text else null
            }.toMap()
        } finally {
            pool.shutdownNow()
        }
    }
}
