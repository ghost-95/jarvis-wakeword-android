package com.jarvis.wakeword

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves your holdings on the phone and looks up their prices. No broker login is used. */
object Portfolios {

    fun all(context: Context) = Portfolio.read(Brain.prefs(context).getString("portfolio", "").orEmpty())

    private fun save(context: Context, all: List<Portfolio.Holding>) =
        Brain.prefs(context).edit().putString("portfolio", Portfolio.write(all)).apply()

    fun remove(context: Context, holding: Portfolio.Holding) =
        save(context, all(context).filter { it != holding })

    /** An answer for a portfolio command, or null if the message is something else. */
    fun handle(context: Context, message: String): String? {
        if (Portfolio.wantsSummary(message)) return summary(context)
        Portfolio.parseRemove(message)?.let { name ->
            val left = all(context).filter { !it.name.equals(name, true) }
            if (left.size == all(context).size) return "$name is not in your portfolio. Say: show portfolio."
            save(context, left)
            return "Removed $name from your portfolio."
        }
        var holding = Portfolio.parseAdd(message) ?: return null
        var note = ""
        if (holding.kind == Portfolio.Kind.FUND) {
            val matches = runCatching { schemes(holding.name) }.getOrElse {
                return "I could not look up that fund, so nothing was added. Check your internet and try again."
            }
            if (matches.size != 1) {
                if (matches.isEmpty()) return "I found no fund called ${holding.name}, so nothing was added."
                return "More than one fund matches, so nothing was added. Say the full name, for example:\n" +
                    matches.take(5).joinToString("\n") { "• ${it.second}" }
            }
            holding = holding.copy(code = matches[0].first, name = matches[0].second)
        } else if (runCatching { price(holding) }.getOrNull() == null) {
            note = " I could not find a live price for it; check the symbol, or remove it."
        }
        val before = all(context)
        save(context, Portfolio.add(before, holding))
        val merged = before.any { it.kind == holding.kind && it.name.equals(holding.name, true) }
        return "Added ${holding.name} (${holding.kind.label})." +
            (if (merged) " It is now one line at your average price." else "") + note
    }

    /** "Import portfolio" with a broker's CSV file attached. */
    fun import(context: Context, message: String, file: Attachment): String? {
        if (!Regex("\\b(import|add|load|update)\\b.*\\b(portfoli\\w*|holdings?)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(message)) return null
        val local = file.localPath?.let { File(it) }?.takeIf { it.isFile && it.length() < 2_000_000 }
        val whole = runCatching {
            if (file.name.endsWith(".xlsx", true)) local?.inputStream()?.use { Spreadsheet.csv(it) }
            else local?.readText()
        }.getOrNull() ?: file.text.orEmpty()
        val kind = if (Regex("\\b(us|american)\\b", RegexOption.IGNORE_CASE).containsMatchIn(message))
            Portfolio.Kind.US else Portfolio.Kind.NSE
        val found = Portfolio.csv(whole, kind)
        if (found.isEmpty()) return "I could not read holdings from ${file.name}. I need columns for name, " +
            "quantity and average price or invested amount." + Portfolio.headings(whole).let {
                if (it.isEmpty()) "" else " The headings I found are: $it"
            }
        save(context, Portfolio.replace(all(context), found))
        return "Imported ${found.size} holdings from ${file.name}. Say: show portfolio."
    }

    /** Network work, so call from a background thread. */
    fun summary(context: Context): String {
        val saved = all(context)
        val why = java.util.concurrent.ConcurrentHashMap<String, String>()
        // A fund from a statement has no scheme code yet; find it once and keep it
        val all = saved.map { h ->
            if (h.kind != Portfolio.Kind.FUND || h.code.isNotEmpty()) h
            else runCatching { patiently { Portfolio.bestScheme(h.name, candidates(h.name)) } }
                .onFailure { why[h.name] = "fund search failed, ${reason(it)}" }
                .onSuccess { if (it == null) why[h.name] = "no single fund matches this name" }
                .getOrNull()?.let { h.copy(code = it.first) } ?: h
        }
        if (all != saved) save(context, all)
        val prices = arrayOfNulls<Portfolio.Price>(all.size)
        fun fetch(i: Int) {
            prices[i] = runCatching { patiently { price(all[i]) } }
                .onFailure { why[all[i].name] = "price request failed, ${reason(it)}" }.getOrNull()
        }
        // The fund service fails when asked for many prices at once, so funds go one at a time
        val (funds, others) = all.indices.partition { all[it].kind == Portfolio.Kind.FUND }
        others.chunked(6).forEach { group ->
            group.map { i -> Thread { fetch(i) }.apply { start() } }.forEach { it.join() }
        }
        funds.forEach { fetch(it) }
        val text = Portfolio.summary(all, prices.toList())
        if (all.isEmpty()) return text
        val sources = "Prices: Yahoo Finance for stocks (unofficial, can be late), AMFI data through mfapi.in " +
            "for funds, CoinGecko for crypto. Information only, not advice."
        val problems = why.entries.joinToString("") { "\n${it.key.take(30)}: ${it.value}" }
        return "$text$problems\n$sources"
    }

    /** Tries three times, waiting a little longer each time. */
    private fun <T> patiently(work: () -> T): T {
        repeat(2) { attempt ->
            runCatching(work).onSuccess { return it }
            Thread.sleep(700L * (attempt + 1))
        }
        return work()
    }

    private fun reason(error: Throwable) = (error.message ?: error.javaClass.simpleName).take(60)

    private fun get(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 10000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            check(connection.responseCode == 200) { "error ${connection.responseCode}" }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun day(millis: Long) = SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(millis))

    /** Funds the price service lists for the first words of a name. */
    private fun candidates(name: String): List<Pair<String, String>> {
        val words = name.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }
        for (count in listOf(3, 2)) {
            val found = JSONArray(get("https://api.mfapi.in/mf/search?q=" +
                URLEncoder.encode(words.take(count).joinToString(" "), "UTF-8")))
            if (found.length() > 0) return (0 until found.length()).map { found.getJSONObject(it) }
                .map { it.getString("schemeCode") to it.getString("schemeName") }
        }
        return emptyList()
    }

    /** Scheme code and name of every fund that has all the words. */
    private fun schemes(name: String): List<Pair<String, String>> {
        fun words(text: String) = text.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val wanted = words(name).filter { it !in listOf("fund", "mutual", "plan", "scheme") }
        if (wanted.isEmpty()) return emptyList()
        val found = JSONArray(get("https://api.mfapi.in/mf/search?q=" +
            URLEncoder.encode(wanted.take(3).joinToString(" "), "UTF-8")))
        val all = (0 until found.length()).map { found.getJSONObject(it) }
            .map { it.getString("schemeCode") to it.getString("schemeName") }
        val exact = all.filter { words(it.second) == words(name) }
        return exact.ifEmpty { all.filter { words(it.second).containsAll(wanted) } }
    }

    private fun price(h: Portfolio.Holding): Portfolio.Price? = when (h.kind) {
        Portfolio.Kind.CRYPTO -> {
            val coin = JSONObject(get("https://api.coingecko.com/api/v3/simple/price?ids=${h.name}" +
                "&vs_currencies=inr&include_last_updated_at=true")).getJSONObject(h.name)
            Portfolio.Price(coin.getDouble("inr"), day(coin.getLong("last_updated_at") * 1000))
        }
        Portfolio.Kind.FUND -> {
            val code = h.code
            if (code.isEmpty()) null else {
                val latest = JSONObject(get("https://api.mfapi.in/mf/$code/latest")).getJSONArray("data").getJSONObject(0)
                Portfolio.Price(latest.getString("nav").toDouble(), latest.getString("date"))
            }
        }
        else -> {
            val symbol = URLEncoder.encode(if (h.kind == Portfolio.Kind.NSE) "${h.name}.NS" else h.name, "UTF-8")
            val meta = JSONObject(get("https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=1d&interval=1d"))
                .getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
            Portfolio.Price(meta.getDouble("regularMarketPrice"), day(meta.getLong("regularMarketTime") * 1000))
        }
    }
}
