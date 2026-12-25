package com.jarvis.wakeword

import android.content.Context
import org.json.JSONObject
import org.w3c.dom.Element
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/** Filings and insider trades straight from the official SEC EDGAR service. US companies only. */
object Finance {

    private class Company(val cik: Long, val ticker: String, val name: String)
    private class Filing(val form: String, val date: String, val folder: String, val document: String)

    /** Returns an answer for a finance command, or null if the message is something else. */
    fun handle(context: Context, message: String): String? {
        val text = message.trim().trimEnd('.', '?', '!')
        Regex("^sec (?:e?mail|contact) (\\S+@\\S+\\.\\S+)$", RegexOption.IGNORE_CASE).find(text)?.let {
            Brain.prefs(context).edit().putString("sec_email", it.groupValues[1]).apply()
            return "Saved. It is sent only to the SEC, which requires a contact address."
        }
        val insider = Regex(
            "^(?:show (?:me )?)?insider (?:trades?|transactions?|activity) (?:for |of |at |in )?(.+)$", RegexOption.IGNORE_CASE
        ).find(text)
        val filings = Regex(
            "^(?:show (?:me )?)?(?:latest )?(?:sec )?filings (?:for |of )?(.+)$", RegexOption.IGNORE_CASE
        ).find(text)
        if (insider == null && filings == null) return null
        val email = Brain.prefs(context).getString("sec_email", "").orEmpty()
        if (email.isEmpty()) return "The SEC asks for a contact address. Type: sec email yourname@example.com"
        return runCatching {
            val company = lookup(email, (insider ?: filings)!!.groupValues[1].trim())
                ?: return "I could not find that US company. Try its ticker, for example NVDA."
            if (insider != null) trades(email, company) else list(email, company)
        }.getOrElse { "The SEC request failed: ${it.message}" }
    }

    private fun fetch(email: String, address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 40000
            connection.setRequestProperty("User-Agent", "JARVIS personal assistant $email")
            if (connection.responseCode != 200) throw Exception("error ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun lookup(email: String, wanted: String): Company? {
        val all = JSONObject(fetch(email, "https://www.sec.gov/files/company_tickers.json"))
        val companies = all.keys().asSequence().map { all.getJSONObject(it) }
            .map { Company(it.getLong("cik_str"), it.getString("ticker"), it.getString("title")) }.toList()
        return companies.firstOrNull { it.ticker.equals(wanted, true) }
            ?: companies.firstOrNull { it.name.startsWith(wanted, true) }
    }

    private fun recent(email: String, company: Company): List<Filing> {
        val json = JSONObject(fetch(email, "https://data.sec.gov/submissions/CIK%010d.json".format(company.cik)))
        val recent = json.getJSONObject("filings").getJSONObject("recent")
        val forms = recent.getJSONArray("form")
        return List(forms.length()) {
            Filing(
                forms.getString(it), recent.getJSONArray("filingDate").getString(it),
                "https://www.sec.gov/Archives/edgar/data/${company.cik}/" +
                    recent.getJSONArray("accessionNumber").getString(it).replace("-", ""),
                recent.getJSONArray("primaryDocument").getString(it)
            )
        }
    }

    private fun list(email: String, company: Company): String {
        val found = recent(email, company).filter { it.form in listOf("10-K", "10-Q", "8-K") }.take(8)
        if (found.isEmpty()) return "No recent 10-K, 10-Q or 8-K for ${company.name}."
        return "${company.name} (${company.ticker}) filings:\n\n" +
            found.joinToString("\n\n") { "${it.date}  ${it.form}\n${it.folder}/${it.document}" }
    }

    private fun Element.value(tag: String): String =
        (getElementsByTagName(tag).item(0) as? Element)?.textContent?.trim().orEmpty()

    private fun trades(email: String, company: Company): String {
        val meaning = mapOf(
            "P" to "BOUGHT", "S" to "SOLD", "A" to "award", "M" to "option exercise",
            "F" to "shares withheld for tax", "G" to "gift"
        )
        val lines = mutableListOf<String>()
        var bought = 0.0
        var sold = 0.0
        var read = 0
        for (filing in recent(email, company).filter { it.form == "4" }.take(8)) {
            Thread.sleep(150) // stay well inside the SEC's request limit
            val xml = runCatching {
                // The listed document is a styled page; the data file has the same name one level up
                fetch(email, "${filing.folder}/${filing.document.substringAfterLast('/')}")
            }.getOrNull() ?: continue
            val factory = DocumentBuilderFactory.newInstance()
            val root = factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
            read++
            val who = root.value("rptOwnerName")
            val role = root.value("officerTitle").ifEmpty {
                if (root.value("isDirector") in listOf("1", "true")) "Director" else "Insider"
            }
            val rows = root.getElementsByTagName("nonDerivativeTransaction")
            for (i in 0 until rows.length) {
                val row = rows.item(i) as Element
                fun amount(tag: String) =
                    (row.getElementsByTagName(tag).item(0) as? Element)?.value("value").orEmpty()
                val code = row.value("transactionCode")
                val shares = amount("transactionShares").toDoubleOrNull() ?: continue
                val price = amount("transactionPricePerShare").toDoubleOrNull() ?: 0.0
                if (code == "P") bought += shares * price
                if (code == "S") sold += shares * price
                lines.add(
                    "${amount("transactionDate")}  ${meaning[code] ?: "code $code"}  $who ($role)\n" +
                        "%,.0f shares".format(shares) + if (price > 0) " at $%,.2f".format(price) else ""
                )
            }
        }
        if (lines.isEmpty()) return "No recent share transactions found for ${company.name}."
        return "${company.name} (${company.ticker}), reported on Form 4:\n\n" +
            lines.take(20).joinToString("\n\n") +
            "\n\nIn $read filings: open-market buys $%,.0f, sales $%,.0f. ".format(bought, sold) +
            "These are reported facts, not investment advice."
    }
}
