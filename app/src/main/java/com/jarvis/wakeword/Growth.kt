package com.jarvis.wakeword

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Location, business ledger and Instagram posts. */
object Growth {

    /** Returns (agent name, reply), or null when the message is something else. */
    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?').replace(",", "")
            .replace(Regex("^(?:(?:hey |ok |okay )?jarvis )?(?:(?:can|could|will) you )?(?:please )?", RegexOption.IGNORE_CASE), "")
        fun match(pattern: String) =
            Regex("^(?:please )?(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)

        match("where am i|locate me|(?:(?:find|show|tell me|get|check|track|what is|what's|do you know) )?my (?:current )?location")?.let {
            return "LOCATE" to whereAmI(context)
        }
        match("(?:remember|save) this (?:place|location) as (.+)")?.let {
            val here = location(context) ?: return "LOCATE" to whyNoLocation(context)
            val name = it.groupValues[1].lowercase()
            Brain.prefs(context).edit()
                .putString("place_$name", "${here.latitude},${here.longitude}").apply()
            return "LOCATE" to "Saved this place as $name."
        }
        match("(?:take me|navigate|directions) to (.+)")?.let {
            val spot = Brain.prefs(context).getString("place_${it.groupValues[1].lowercase()}", null)
                ?: return null
            return "LOCATE" to open(context, "google.navigation:q=$spot", "Starting navigation.")
        }
        match("(?:find |show )?(.+?) (?:near me|nearby)")?.let {
            val what = Uri.encode(it.groupValues[1])
            return "LOCATE" to open(context, "geo:0,0?q=$what", "Opening places near you.")
        }

        match("(?:add )?(sale|expense)(?: of)? (?:rs\\.? |₹ ?)?(\\d+(?:\\.\\d+)?)(?: rupees)?(?: (?:for |from |on )?(.+))?")?.let {
            val entry = JSONObject()
                .put("kind", it.groupValues[1].lowercase())
                .put("amount", it.groupValues[2].toDouble())
                .put("note", it.groupValues[3])
                .put("day", day())
            store(context, ledger(context).put(entry))
            return "BUSINESS" to "Recorded ${entry.getString("kind")} of ₹${it.groupValues[2]}."
        }
        match("(?:show )?(?:my )?(?:business (?:summary|report)|profit)(?: today)?")?.let {
            return "BUSINESS" to summary(context)
        }
        match("undo (?:the )?last (?:entry|sale|expense)")?.let {
            val all = ledger(context)
            if (all.length() == 0) return "BUSINESS" to "There is nothing to undo."
            val gone = all.remove(all.length() - 1) as JSONObject
            store(context, all)
            return "BUSINESS" to "Removed ${gone.getString("kind")} of ₹${gone.getDouble("amount")}."
        }
        match("export (?:my )?(?:business|sales|ledger)(?: report| data)?")?.let {
            val all = ledger(context)
            val rows = (0 until all.length()).joinToString("\n") {
                val e = all.getJSONObject(it)
                // Quoted, and a leading formula sign removed, so the sheet treats notes as text
                val note = e.getString("note").trimStart('=', '+', '-', '@').replace("\"", "'")
                "${e.getString("day")},${e.getString("kind")},${e.getDouble("amount")},\"$note\""
            }
            val name = "jarvis-business-${System.currentTimeMillis()}.csv"
            val saved = Extras.download(context, name, "text/csv") {
                it.write("date,type,amount,note\n$rows".toByteArray())
            }
            return "BUSINESS" to if (saved) "Saved $name in Downloads." else "Export failed."
        }
        return null
    }

    private fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun ledger(context: Context) =
        JSONArray(Brain.prefs(context).getString("ledger", "[]"))

    private fun store(context: Context, all: JSONArray) {
        Brain.prefs(context).edit().putString("ledger", all.toString()).apply()
    }

    private fun summary(context: Context): String {
        val all = ledger(context)
        val entries = List(all.length()) { all.getJSONObject(it) }
        fun line(title: String, chosen: List<JSONObject>): String {
            fun total(kind: String) =
                chosen.filter { it.getString("kind") == kind }.sumOf { it.getDouble("amount") }
            val sales = total("sale")
            val costs = total("expense")
            return "$title: sales ₹%.0f, expenses ₹%.0f, profit ₹%.0f".format(sales, costs, sales - costs)
        }
        return line("Today", entries.filter { it.getString("day") == day() }) + "\n" +
            line("This month", entries.filter { it.getString("day").startsWith(day().take(7)) })
    }

    @Suppress("DEPRECATION")
    private fun location(context: Context): Location? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        return runCatching {
            val manager = context.getSystemService(LocationManager::class.java)
            val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
            var found: Location? = null
            val wait = CountDownLatch(1)
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    found = location
                    wait.countDown()
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Needed before Android 11")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            // Ask every provider at once and take whichever answers first
            providers.forEach {
                runCatching { manager.requestSingleUpdate(it, listener, Looper.getMainLooper()) }
            }
            if (providers.isNotEmpty()) wait.await(15, TimeUnit.SECONDS)
            manager.removeUpdates(listener)
            found ?: providers.mapNotNull {
                runCatching { manager.getLastKnownLocation(it) }.getOrNull()
            }.maxByOrNull { it.time }
        }.getOrNull()
    }

    /** Says which of the three usual problems it is. */
    private fun whyNoLocation(context: Context): String {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) return "Location is not allowed. Open Settings, Apps, JARVIS, Permissions, Location."
        val manager = context.getSystemService(LocationManager::class.java)
        val on = manager.getProviders(true).any { it != LocationManager.PASSIVE_PROVIDER }
        if (!on) return "Your phone's location is off. Turn it on and ask again."
        return "No location fix yet. Keep JARVIS open, go near a window and ask again."
    }

    @Suppress("DEPRECATION")
    private fun whereAmI(context: Context): String {
        val here = location(context) ?: return whyNoLocation(context)
        val address = runCatching {
            Geocoder(context).getFromLocation(here.latitude, here.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        }.getOrNull()
        return "You are near " +
            (address ?: "latitude %.4f, longitude %.4f".format(here.latitude, here.longitude)) + "."
    }

    private fun open(context: Context, uri: String, reply: String): String {
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse(uri)), reply)
    }

    private fun start(context: Context, intent: Intent, reply: String): String {
        if (!ChatActivity.visible && !Settings.canDrawOverlays(context)) {
            return "Open JARVIS first, or allow it to open apps in Settings."
        }
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Brain.handsOff = true
            reply
        } catch (e: Exception) {
            "No app on this phone can do that."
        }
    }

    /** Makes the picture, copies the caption and opens Instagram. The user taps Share. */
    fun post(context: Context, headline: String, caption: String): String {
        if (Build.VERSION.SDK_INT < 29) return "$headline\n\n$caption"
        val picture = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val back = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 1080f, 1080f,
                Color.rgb(6, 14, 30), Color.rgb(12, 90, 140), Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, 1080f, 1080f, back)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 96f
            isFakeBoldText = true
        }
        val layout = StaticLayout.Builder.obtain(headline, 0, headline.length, paint, 900)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(6).build()
        canvas.translate(90f, (1080 - layout.height) / 2f)
        layout.draw(canvas)
        val brand = Brain.prefs(context).getString("brand", "").orEmpty()
        paint.textSize = 40f
        canvas.drawText(brand, 0f, layout.height + (1080 - layout.height) / 2f - 60f, paint)

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "jarvis-post-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return "I could not save the picture."
        context.contentResolver.openOutputStream(uri)
            ?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("caption", caption))

        val share = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .setPackage("com.instagram.android")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val status = start(context, share, "Opening Instagram. Paste the caption, then tap Share.")
        return "$status The picture is saved in Pictures.\n\nCaption:\n$caption"
    }
}
