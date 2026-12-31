package com.jarvis.wakeword

import java.util.Locale

/** What you own. Plain Kotlin, so the reading and adding up can be tested. */
object Portfolio {

    enum class Kind(val label: String, val currency: String) {
        NSE("Indian stock", "₹"), US("US stock", "$"), FUND("Mutual fund", "₹"), CRYPTO("Crypto", "₹")
    }

    /** [cost] is what one unit was bought at. [code] is the fund's scheme code. */
    data class Holding(
        val kind: Kind, val name: String, val quantity: Double, val cost: Double, val code: String = ""
    )

    class Price(val value: Double, val asOf: String)

    private val COINS = mapOf(
        "bitcoin" to "bitcoin", "btc" to "bitcoin", "ethereum" to "ethereum", "eth" to "ethereum",
        "solana" to "solana", "sol" to "solana", "dogecoin" to "dogecoin", "doge" to "dogecoin",
        "xrp" to "ripple", "ripple" to "ripple", "cardano" to "cardano", "ada" to "cardano",
        "bnb" to "binancecoin", "tether" to "tether", "usdt" to "tether", "litecoin" to "litecoin",
        "ltc" to "litecoin", "shiba inu" to "shiba-inu"
    )

    private const val NUMBER = "([0-9][0-9,]*(?:\\.[0-9]+)?)"
    private fun number(text: String) = text.replace(",", "").toDoubleOrNull()

    private val ADD = Regex(
        "^(?:please )?(?:add|i bought|bought) $NUMBER (.+?) (?:at|@|for) (?:rs\\.? ?|inr |₹|\\$)?$NUMBER" +
            "(?: (?:each|rupees|dollars|per (?:share|unit|coin)))?(?: (?:to|in) (?:my )?portfolio)?$",
        RegexOption.IGNORE_CASE
    )

    /** A new holding from a sentence, or null when the sentence is about something else. */
    fun parseAdd(message: String): Holding? {
        val found = ADD.find(message.trim().trimEnd('.', '!')) ?: return null
        val quantity = number(found.groupValues[1]) ?: return null
        val cost = number(found.groupValues[3]) ?: return null
        if (quantity <= 0 || cost <= 0) return null
        val what = found.groupValues[2].trim()
        val low = what.lowercase(Locale.ROOT)
        COINS[low.removeSuffix(" coins").removeSuffix(" coin")]?.let {
            return Holding(Kind.CRYPTO, it, quantity, cost)
        }
        Regex("^(?:units? of (.+?)(?: mutual)?(?: fund)?|(.+?)(?: mutual)? fund units?)$").find(low)?.let {
            val name = it.groupValues[1].ifEmpty { it.groupValues[2] }
            return Holding(Kind.FUND, name, quantity, cost)
        }
        val stock = Regex("^(?:(us|american) )?(?:shares? of (.+)|(.+?) (?:(us|american) )?(?:shares?|stocks?))$")
            .find(low) ?: return null
        val symbol = stock.groupValues[2].ifEmpty { stock.groupValues[3] }
        val american = stock.groupValues[1].isNotEmpty() || stock.groupValues[4].isNotEmpty() ||
            symbol.endsWith(" us")
        val clean = symbol.removeSuffix(" us").replace(" ", "").uppercase(Locale.ROOT)
        if (!clean.matches(Regex("[A-Z0-9&.-]{1,20}"))) return null
        return Holding(if (american) Kind.US else Kind.NSE, clean, quantity, cost)
    }

    fun parseRemove(message: String) = Regex(
        "^(?:please )?(?:remove|delete|sold all) (.+?) from (?:my )?portfolio$", RegexOption.IGNORE_CASE
    ).find(message.trim().trimEnd('.', '!'))?.groupValues?.get(1)?.trim()

    fun wantsSummary(message: String) = Regex(
        "^(?:please )?(?:(?:show|check|open|how is|how's|what is|what's) )?(?:me )?(?:my )?" +
            "(?:portfolio|investments)(?: (?:doing|worth|today|value))?$", RegexOption.IGNORE_CASE
    ).matches(message.trim().trimEnd('.', '!', '?'))

    private fun same(a: Holding, b: Holding) = a.kind == b.kind && a.name.equals(b.name, true)

    /** Buying more of the same thing keeps one line at the average price. */
    fun add(all: List<Holding>, new: Holding): List<Holding> {
        val old = all.firstOrNull { same(it, new) } ?: return all + new
        val quantity = old.quantity + new.quantity
        val cost = (old.quantity * old.cost + new.quantity * new.cost) / quantity
        return all.map { if (it === old) old.copy(quantity = quantity, cost = cost) else it }
    }

    /** An imported statement says what you hold now, so it replaces the old line. */
    fun replace(all: List<Holding>, new: List<Holding>) =
        all.filter { old -> new.none { same(old, it) } } + new

    fun write(all: List<Holding>) = all.joinToString("\n") {
        listOf(it.kind.name, it.name.replace("\t", " "), it.quantity, it.cost, it.code).joinToString("\t")
    }

    fun read(text: String) = text.split("\n").mapNotNull { line ->
        val part = line.split("\t")
        if (part.size < 5) return@mapNotNull null
        Holding(
            runCatching { Kind.valueOf(part[0]) }.getOrNull() ?: return@mapNotNull null, part[1],
            part[2].toDoubleOrNull() ?: return@mapNotNull null, part[3].toDoubleOrNull() ?: return@mapNotNull null, part[4]
        )
    }

    private fun cells(line: String): List<String> {
        val out = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        line.forEach {
            when {
                it == '"' -> quoted = !quoted
                it == ',' && !quoted -> { out.add(cell.toString().trim()); cell.clear() }
                else -> cell.append(it)
            }
        }
        out.add(cell.toString().trim())
        return out
    }

    /** A column heading without units, brackets or spelling differences. */
    private fun heading(cell: String) = cell.lowercase(Locale.ROOT)
        .replace(Regex("\\(.*?\\)|\\[.*?]|[₹$.]|\\binr\\b"), " ")
        .replace("average", "avg").replace("number of", "no of")
        .replace(Regex("\\s+"), " ").trim()

    private val NAMES = listOf("instrument", "symbol", "stock name", "stock", "scrip", "scrip name", "security name",
        "company name", "company", "scheme name", "scheme", "fund name", "fund", "investment name", "investment",
        "asset name", "name")
    private val FUND_HEADINGS = listOf("scheme name", "scheme", "fund name", "fund")
    private val COUNTS = listOf("qty", "quantity", "units", "quantity available", "total quantity", "total units",
        "holding quantity", "holding units", "units held", "balance units", "no of units", "current units",
        "no of shares", "shares")
    private val COSTS = listOf("avg cost", "avg price", "avg cost price", "avg buy price", "avg nav", "buy price",
        "avg buy nav", "avg purchase nav", "avg purchase price", "purchase price", "avg unit cost")
    private val TOTALS = listOf("invested amount", "invested value", "invested", "total invested", "amount invested",
        "investment amount", "cost value", "buy value", "total cost")
    private val FUND_NAME = Regex("\\b(fund|fof|direct|growth|elss|index)\\b", RegexOption.IGNORE_CASE)

    /** Holdings from a broker's CSV file. Empty when the columns are not recognised. */
    fun csv(text: String, stockKind: Kind = Kind.NSE): List<Holding> {
        val rows = text.removePrefix("\uFEFF").split(Regex("\r?\n")).map { cells(it) }
        for ((at, row) in rows.withIndex()) {
            val head = row.map { heading(it) }
            // The most exact name column wins when there are several
            val name = NAMES.firstNotNullOfOrNull { wanted -> head.indexOf(wanted).takeIf { it >= 0 } } ?: continue
            val count = head.indexOfFirst { it in COUNTS }
            val cost = head.indexOfFirst { it in COSTS }
            val total = head.indexOfFirst { it in TOTALS }
            if (count < 0 || (cost < 0 && total < 0)) continue
            val found = rows.drop(at + 1).mapNotNull { line ->
                val title = line.getOrNull(name).orEmpty()
                if (title.isEmpty() || title.lowercase(Locale.ROOT).startsWith("total")) return@mapNotNull null
                val quantity = number(line.getOrNull(count).orEmpty()) ?: return@mapNotNull null
                if (quantity <= 0) return@mapNotNull null
                val paid = (if (cost >= 0) number(line.getOrNull(cost).orEmpty()) else null)
                    ?: (if (total >= 0) number(line.getOrNull(total).orEmpty())?.div(quantity) else null)
                    ?: return@mapNotNull null
                val kind = if (head[name] in FUND_HEADINGS || FUND_NAME.containsMatchIn(title)) Kind.FUND else stockKind
                Holding(kind, if (kind == Kind.FUND) title else title.uppercase(Locale.ROOT), quantity, paid)
            }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    /** The line that looks most like column headings, to show what a file really contains. */
    fun headings(text: String): String = text.split(Regex("\r?\n")).take(40)
        .map { line -> cells(line).filter { it.isNotEmpty() && number(it) == null } }
        .maxByOrNull { it.size }.orEmpty().joinToString(", ").take(300)

    private val FILLER = setOf("fund", "mutual", "plan", "scheme", "option", "the")
    private fun fundWords(text: String) = text.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+"))
        .filter { it.isNotEmpty() && it !in FILLER }.toSet()

    /** The one scheme that fits [name] best, from pairs of code and scheme name. Null when unsure. */
    fun bestScheme(name: String, schemes: List<Pair<String, String>>): Pair<String, String>? {
        val wanted = fundWords(name)
        if (wanted.isEmpty()) return null
        val payout = setOf("idcw", "dividend", "bonus")
        val fits = schemes.map { it to fundWords(it.second) }.filter { (_, words) ->
            words.containsAll(wanted) && (words - wanted).none { it in payout || it == "direct" || it == "regular" }
        }
        val fewest = fits.minOfOrNull { (it.second - wanted).size } ?: return null
        return fits.filter { (it.second - wanted).size == fewest }.singleOrNull()?.first
    }

    private fun money(symbol: String, value: Double) = symbol + String.format(Locale.US, "%,.2f", value)

    private fun change(symbol: String, now: Double, paid: Double): String {
        val gain = now - paid
        val sign = if (gain < 0) "-" else "+"
        val percent = if (paid > 0) " (" + sign + String.format(Locale.US, "%.1f%%", Math.abs(gain) / paid * 100) + ")" else ""
        return sign + money(symbol, Math.abs(gain)) + percent
    }

    /** [prices] are in the same order as [all]; null means no price was found. */
    fun summary(all: List<Holding>, prices: List<Price?>): String {
        if (all.isEmpty()) return "Your portfolio is empty. Say: add 10 TCS shares at 3500, " +
            "or attach a CSV from your broker and say: import portfolio."
        val lines = all.mapIndexed { i, h ->
            val price = prices.getOrNull(i)
            val count = String.format(Locale.US, "%.4f", h.quantity).trimEnd('0').trimEnd('.')
            "${h.name} (${h.kind.label}) × $count: " + if (price == null) "price not found" else
                money(h.kind.currency, h.quantity * price.value) + ", " +
                    change(h.kind.currency, h.quantity * price.value, h.quantity * h.cost) + ", price of ${price.asOf}"
        }
        val totals = all.indices.filter { prices.getOrNull(it) != null }.groupBy { all[it].kind.currency }
            .map { (symbol, at) ->
                val now = at.sumOf { all[it].quantity * prices[it]!!.value }
                val paid = at.sumOf { all[it].quantity * all[it].cost }
                "Total in $symbol: ${money(symbol, now)}, ${change(symbol, now, paid)}"
            }
        val missing = all.indices.count { prices.getOrNull(it) == null }
        return (totals + lines + listOfNotNull(
            if (missing > 0) "$missing without a price, left out of the totals." else null
        )).joinToString("\n")
    }
}
