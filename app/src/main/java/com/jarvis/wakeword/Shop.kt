package com.jarvis.wakeword

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Product catalogue and listings. Nothing is published: the owner uploads and confirms. */
object Shop {

    const val PROMPT = "Write an online marketplace listing for the product in this photo. " +
        "Reply with only JSON: {\"title\": string under 140 characters, \"description\": string, " +
        "\"tags\": array of up to 13 short strings, \"price\": number, a suggested price in rupees}. " +
        "Describe only what you can see or were told. Do not invent brand, material, size or claims."

    private fun all(context: Context) =
        JSONArray(Brain.prefs(context).getString("catalogue", "[]").orEmpty())

    private fun store(context: Context, products: JSONArray) {
        Brain.prefs(context).edit().putString("catalogue", products.toString()).apply()
    }

    /** Saves the drafted listing and a marketplace-ready copy of the photo. */
    fun add(context: Context, draft: String, photo: Attachment, price: String?): String {
        val product = runCatching {
            JSONObject(draft.substring(draft.indexOf('{'), draft.lastIndexOf('}') + 1))
        }.getOrNull() ?: return draft
        price?.toDoubleOrNull()?.let { product.put("price", it) }
        product.put("cost", 0).put("stock", 1)
        val products = all(context).put(product)
        store(context, products)
        val picture = prepare(context, photo, products.length())
        return "Saved as product ${products.length()}.\n\n${text(product)}\n\n$picture\n" +
            "Check every detail and the price. Say \"copy listing ${products.length()}\" to paste it."
    }

    private fun text(product: JSONObject): String {
        val tags = product.optJSONArray("tags") ?: JSONArray()
        return "${product.optString("title")}\nPrice: ₹%.0f\n\n".format(product.optDouble("price", 0.0)) +
            "${product.optString("description")}\n\nTags: " +
            (0 until tags.length()).joinToString(", ") { tags.getString(it) }
    }

    /** A 2000 x 2000 photo on white, the shape most marketplaces accept. */
    private fun prepare(context: Context, photo: Attachment, number: Int): String {
        if (Build.VERSION.SDK_INT < 29) return ""
        return runCatching {
            val bytes = Base64.decode(photo.data, Base64.DEFAULT)
            val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!
            val square = Bitmap.createBitmap(2000, 2000, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(square)
            canvas.drawColor(Color.WHITE)
            val scale = minOf(1900f / source.width, 1900f / source.height)
            val width = source.width * scale
            val height = source.height * scale
            val left = (2000 - width) / 2
            val top = (2000 - height) / 2
            canvas.drawBitmap(source, null, RectF(left, top, left + width, top + height),
                Paint(Paint.FILTER_BITMAP_FLAG))
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "product-$number-${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            }
            val uri = context.contentResolver
                .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!
                .use { square.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            "A square photo is saved in Pictures."
        }.getOrDefault("The photo could not be prepared.")
    }

    fun handle(context: Context, message: String): Pair<String, String>? {
        val command = message.trim().trimEnd('.', '!', '?')
        fun match(pattern: String) =
            Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(command)
        fun shop(reply: String) = "BUSINESS" to reply

        match("(?:show )?(?:my )?(?:catalogue|catalog|products)")?.let {
            val products = all(context)
            if (products.length() == 0) return shop("No products yet. Attach a photo and say: list this product.")
            return shop((0 until products.length()).joinToString("\n") {
                val p = products.getJSONObject(it)
                "${it + 1}. ${p.optString("title").take(50)} · ₹%.0f · stock ${p.optInt("stock")}"
                    .format(p.optDouble("price", 0.0))
            })
        }
        match("(copy|show) listing (\\d+)")?.let {
            val products = all(context)
            val product = products.optJSONObject((it.groupValues[2].toIntOrNull() ?: 0) - 1)
                ?: return shop("There is no product with that number.")
            val listing = text(product)
            if (it.groupValues[1].equals("copy", true)) {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("listing", listing))
                return shop("Copied. Paste it into the seller app and check it before publishing.")
            }
            return shop(listing)
        }
        match("set (price|cost|stock) (?:of )?(?:product )?(\\d+) (?:to )?(\\d+)")?.let {
            val (field, number, value) = it.destructured
            val products = all(context)
            val product = products.optJSONObject((number.toIntOrNull() ?: 0) - 1)
                ?: return shop("There is no product with that number.")
            product.put(field.lowercase(), value.toLong())
            store(context, products)
            return shop("Product $number $field is now $value.")
        }
        match("delete product (\\d+)")?.let {
            val products = all(context)
            val index = (it.groupValues[1].toIntOrNull() ?: 0) - 1
            if (index !in 0 until products.length()) return shop("There is no product with that number.")
            products.remove(index)
            store(context, products)
            return shop("Deleted. Later products moved up by one number.")
        }
        match("export (?:my )?(?:listings|catalogue|catalog|products)")?.let {
            val products = all(context)
            // Quoted, with formula signs removed, so a spreadsheet reads it all as text
            fun cell(value: String) =
                "\"" + value.trimStart('=', '+', '-', '@', '\t').replace("\"", "\"\"") + "\""
            val rows = (0 until products.length()).joinToString("\n") {
                val p = products.getJSONObject(it)
                val tags = p.optJSONArray("tags") ?: JSONArray()
                listOf(
                    p.optString("title"), p.optString("description"),
                    (0 until tags.length()).joinToString(", ") { i -> tags.getString(i) },
                    p.optString("price"), p.optString("stock")
                ).joinToString(",") { value -> cell(value) }
            }
            val name = "jarvis-listings-${System.currentTimeMillis()}.csv"
            val done = Extras.download(context, name, "text/csv") {
                it.write("title,description,tags,price,quantity\n$rows".toByteArray())
            }
            return shop(if (done) "Saved $name in Downloads." else "Export failed.")
        }
        match("(?:show )?profit (?:of |for )?product (\\d+)(?: fees? (\\d+) ?%?)?(?: shipping (\\d+))?")?.let {
            val product = all(context).optJSONObject((it.groupValues[1].toIntOrNull() ?: 0) - 1)
                ?: return shop("There is no product with that number.")
            return shop(profit(product.optDouble("price", 0.0), product.optDouble("cost", 0.0),
                it.groupValues[2], it.groupValues[3]))
        }
        match("profit (?:on )?(\\d+) cost (\\d+)(?: fees? (\\d+) ?%?)?(?: shipping (\\d+))?")?.let {
            return shop(profit(it.groupValues[1].toDouble(), it.groupValues[2].toDouble(),
                it.groupValues[3], it.groupValues[4]))
        }
        return null
    }

    private fun profit(price: Double, cost: Double, feePercent: String, shipping: String): String {
        val fee = price * (feePercent.toDoubleOrNull() ?: 0.0) / 100
        val post = shipping.toDoubleOrNull() ?: 0.0
        val left = price - cost - fee - post
        val margin = if (price > 0) left / price * 100 else 0.0
        return "Price ₹%.0f − cost ₹%.0f − fee ₹%.0f − shipping ₹%.0f = ₹%.0f (%.0f%% margin), before tax."
            .format(price, cost, fee, post, left, margin)
    }
}
