package com.jarvis.wakeword

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object FinanceIntel {

    private const val PREFS = "finance_intel_graph"
    private const val KEY_NODES = "nodes"
    private const val KEY_EDGES = "edges"

    private fun store(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadArray(context: Context, key: String): JSONArray =
        runCatching { JSONArray(store(context).getString(key, "[]")) }.getOrDefault(JSONArray())

    @Synchronized
    fun addEntity(context: Context, id: String, type: String, label: String) {
        val nodes = loadArray(context, KEY_NODES)
        for (i in 0 until nodes.length()) {
            if (nodes.getJSONObject(i).optString("id") == id) return
        }
        nodes.put(JSONObject().put("id", id).put("type", type).put("label", label))
        store(context).edit().putString(KEY_NODES, nodes.toString()).apply()
    }

    @Synchronized
    fun link(context: Context, fromId: String, relation: String, toId: String) {
        val edges = loadArray(context, KEY_EDGES)
        edges.put(JSONObject().put("from", fromId).put("rel", relation).put("to", toId))
        store(context).edit().putString(KEY_EDGES, edges.toString()).apply()
    }

    fun clearGraph(context: Context) {
        store(context).edit().clear().apply()
    }

    fun graphSummary(context: Context): String {
        val nodes = loadArray(context, KEY_NODES)
        val edges = loadArray(context, KEY_EDGES)
        if (nodes.length() == 0) return ""
        val sb = StringBuilder()
        sb.append("ENTITIES (${nodes.length()})\n")
        for (i in 0 until nodes.length()) {
            val n = nodes.getJSONObject(i)
            sb.append("• [${n.optString("type")}] ${n.optString("label")} (${n.optString("id")})\n")
        }
        sb.append("\nRELATIONSHIPS (${edges.length()})\n")
        for (i in 0 until edges.length()) {
            val e = edges.getJSONObject(i)
            sb.append("• ${e.optString("from")} —${e.optString("rel")}→ ${e.optString("to")}\n")
        }
        return sb.toString().trim()
    }

    private fun fetchSecTickers(): JSONObject? = runCatching {
        val conn = URL("https://www.sec.gov/files/company_tickers.json").openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "JarvisAndroidApp contact@example.com")
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val body = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        JSONObject(body)
    }.getOrNull()

    fun lookupFilings(context: Context, ticker: String): String {
        addEntity(context, "co:$ticker", "COMPANY", ticker)
        if (ticker.endsWith(".NS") || ticker.endsWith(".BO")) {
            link(context, "co:$ticker", "LISTED_ON", if (ticker.endsWith(".NS")) "NSE" else "BSE")
            return "Indian exchange ticker detected ($ticker).\n" +
                "Live NSE/BSE API connector is not configured yet.\n" +
                "Node saved to Knowledge Graph for future filings."
        }
        val map = fetchSecTickers() ?: return "Could not reach SEC EDGAR right now (check network)."
        val match = map.keys().asSequence()
            .map { map.getJSONObject(it) }
            .firstOrNull { it.optString("ticker").equals(ticker, ignoreCase = true) }
            ?: return "Ticker $ticker not found in SEC company_tickers.json."

        val cik = match.optLong("cik_str").toString().padStart(10, '0')
        val title = match.optString("title")
        addEntity(context, "co:$ticker", "COMPANY", "$title ($ticker)")
        addEntity(context, "cik:$cik", "SEC_CIK", "CIK $cik")
        link(context, "co:$ticker", "HAS_CIK", "cik:$cik")
        return "SEC EDGAR MATCH (Reported Data)\nCompany: $title\nTicker: $ticker\nCIK: $cik\n\n" +
            "Filing Feed: https://data.sec.gov/submissions/CIK$cik.json\n" +
            "Supported types: 10-K, 10-Q, 8-K.\n\n" +
            "Saved to Knowledge Graph."
    }

    fun lookupInsiders(context: Context, ticker: String): String {
        addEntity(context, "co:$ticker", "COMPANY", ticker)
        return "INSIDER TRANSACTIONS — $ticker\n" +
            "Use SEC Form 4 filings for verified reported insider buys/sells.\n" +
            "Reminder: Insider trades are factual disclosures, not guaranteed investment signals."
    }

    fun researchCompany(context: Context, ticker: String): String {
        addEntity(context, "co:$ticker", "COMPANY", ticker)
        val found = Brain.find(context, "$ticker latest annual report 10-K risks and financial overview").first
        return Brain.think(
            context,
            "Summarize the key financial profile, recent disclosures, and risks for $ticker " +
                "using ONLY these search results (do not invent numbers, clearly mark unknowns):\n$found"
        )
    }
}
