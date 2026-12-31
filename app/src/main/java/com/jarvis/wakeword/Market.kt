package com.jarvis.wakeword

import java.util.Locale

/** Which price is being asked for, and how to turn it into Indian units. Plain Kotlin. */
object Market {

    enum class Item(val symbol: String, val title: String) {
        GOLD("GC=F", "Gold"), SILVER("SI=F", "Silver"), CRUDE("CL=F", "Crude oil"),
        NIFTY("^NSEI", "Nifty 50"), SENSEX("^BSESN", "Sensex"), DOLLAR("INR=X", "US dollar")
    }

    private val ASK = Regex(
        "^(?:what(?:'s| is) )?(?:the )?(?:live |current |today'?s )?(gold|silver|crude oil|nifty(?: 50)?|sensex|dollar)" +
            "(?: (?:price|rate|level))?(?: today| now)?$"
    )

    /** Only a short, direct question. Anything longer goes to search. */
    fun asked(message: String): Item? {
        val said = message.lowercase(Locale.ROOT).trim().trimEnd('?', '.', '!')
        val word = ASK.find(said)?.groupValues?.get(1) ?: return null
        // "dollar" or "gold" alone is not a price question
        if (!said.contains(Regex("price|rate|level|live|today|current|nifty|sensex"))) return null
        return when {
            word == "gold" -> Item.GOLD
            word == "silver" -> Item.SILVER
            word == "crude oil" -> Item.CRUDE
            word.startsWith("nifty") -> Item.NIFTY
            word == "sensex" -> Item.SENSEX
            else -> Item.DOLLAR
        }
    }

    private const val OUNCE = 31.1035

    fun line(item: Item, price: Double, rupeesPerDollar: Double?): String {
        fun n(value: Double) = String.format(Locale.US, "%,.2f", value)
        return when (item) {
            Item.NIFTY, Item.SENSEX -> "${item.title}: ${n(price)} points"
            Item.DOLLAR -> "US dollar: ₹${n(price)}"
            Item.CRUDE -> "Crude oil: $${n(price)} a barrel"
            Item.GOLD, Item.SILVER -> {
                val grams = if (item == Item.GOLD) 10 else 1000
                "${item.title}: $${n(price)} an ounce" + (rupeesPerDollar?.let {
                    ", about ₹${n(price * it / OUNCE * grams)} for ${if (grams == 10) "10 g" else "1 kg"}. " +
                        "Shop prices in India are higher because of duty and GST"
                } ?: "")
            }
        }
    }
}
