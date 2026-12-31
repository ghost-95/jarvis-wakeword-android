package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Prices straight from a market data service, not from search snippets. */
object LiveData {

    private fun quote(symbol: String): Pair<Double, Long> {
        val connection = URL("https://query1.finance.yahoo.com/v8/finance/chart/" +
            URLEncoder.encode(symbol, "UTF-8")).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            check(connection.responseCode == 200) { "error ${connection.responseCode}" }
            val meta = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                .getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
            return meta.getDouble("regularMarketPrice") to meta.getLong("regularMarketTime") * 1000
        } finally {
            connection.disconnect()
        }
    }

    fun answer(context: Context, message: String): String? {
        val item = Market.asked(message) ?: return null
        if (Offline.active(context)) return "Live prices need online mode."
        return runCatching {
            val (price, at) = quote(item.symbol)
            val rupees = if (item == Market.Item.GOLD || item == Market.Item.SILVER)
                runCatching { quote("INR=X").first }.getOrNull() else null
            val time = SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(at))
            "${Market.line(item, price, rupees)}.\nAs of $time, from Yahoo Finance; it can be late."
        }.getOrNull()
    }
}
