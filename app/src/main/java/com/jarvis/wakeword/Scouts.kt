package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Weather, navigation and an audit of what installed apps are allowed to do. */
object Scouts {

    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?').lowercase()
            .replace(Regex("^(?:(?:hey |ok )?jarvis[, ]+)?(?:(?:can|could) you )?(?:please )?"), "")
        weather(context, text)?.let { return "SCOUT" to it }
        navigate(context, text)?.let { return "DEVICE" to it }
        if (Regex("^(?:check|audit|scan) (?:my |the )?apps(?: permissions)?$|^app (?:audit|permissions)$").matches(text))
            return "SENTINEL" to audit(context)
        return null
    }

    // ---------- weather (open-meteo.com, no key needed) ----------

    private fun json(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 8000
        return JSONObject(connection.inputStream.use { String(it.readBytes()) })
    }

    private fun sky(code: Int) = when (code) {
        0 -> "clear"
        1, 2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "foggy"
        in 51..57 -> "drizzling"
        in 61..67, in 80..82 -> "rainy"
        in 71..77, 85, 86 -> "snowy"
        in 95..99 -> "stormy"
        else -> "unsettled"
    }

    private fun weather(context: Context, text: String): String? {
        val asked = Regex("^(?:what(?:'s| is)|how(?:'s| is)|tell me|show me|check)?\\s*(?:the |today's |tomorrow's )?(?:weather|mausam|temperature)\\b.*")
            .matches(text) || Regex("\\b(will it|is it going to) rain\\b|\\brain (today|tomorrow)\\b").containsMatchIn(text)
        if (!asked) return null
        val city = Regex("\\b(?:in|at|for|of) (.+)$").find(text)?.groupValues?.get(1)
            ?.replace(Regex("\\b(today|tomorrow|tonight|right now|now|the next few days)\\b"), "")?.trim().orEmpty()
        return runCatching {
            var place = city
            val spot: Pair<Double, Double>
            if (city.isNotEmpty()) {
                val found = json("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(city, "UTF-8"))
                    .optJSONArray("results")?.optJSONObject(0) ?: return "I could not find a place called $city."
                place = found.optString("name")
                spot = found.getDouble("latitude") to found.getDouble("longitude")
            } else {
                spot = here(context) ?: return "I do not know where you are. Turn location on, or say: weather in your city."
                place = "your area"
            }
            val data = json("https://api.open-meteo.com/v1/forecast?latitude=${spot.first}&longitude=${spot.second}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=2")
            val now = data.getJSONObject("current")
            val days = data.getJSONObject("daily")
            val day = if ("tomorrow" in text) 1 else 0
            val outlook = "${if (day == 1) "Tomorrow" else "Today"}: ${sky(days.getJSONArray("weather_code").getInt(day))}, " +
                "${days.getJSONArray("temperature_2m_min").getDouble(day).toInt()} to " +
                "${days.getJSONArray("temperature_2m_max").getDouble(day).toInt()}°C, " +
                "rain chance ${days.getJSONArray("precipitation_probability_max").optInt(day)}%."
            val current = if (day == 1) "" else "${now.getDouble("temperature_2m").toInt()}°C in $place, " +
                "feels like ${now.getDouble("apparent_temperature").toInt()}°C, ${sky(now.getInt("weather_code"))}. "
            current + (if (day == 1) "$place. " else "") + outlook + " Source: Open-Meteo."
        }.getOrElse { "I could not get the weather. Check the internet." }
    }

    private fun here(context: Context): Pair<Double, Double>? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val manager = context.getSystemService(LocationManager::class.java)
        return manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }?.let { it.latitude to it.longitude }
    }

    // ---------- navigation ----------

    private fun navigate(context: Context, text: String): String? {
        val trip = Regex("^(?:navigate|directions|route|take me|drive me)(?: me)? to (.+?)(?: (?:by|on) (bike|motorcycle|scooter|car|foot|walking|bus|metro|train|public transport))?$")
            .find(text)
        val near = Regex("^(?:(?:find|show)(?: me)? )?(?:the )?(?:nearest (.+)|(.+?) (?:near me|nearby|near by))$").find(text)
        if (trip == null && near == null) return null
        // Questions and news are not places to drive to
        if (trip == null && Regex("^(what|how|who|why|is|are|any|news)\\b|\\b(news|score|price)\\b").containsMatchIn(text)) return null
        if (!ChatActivity.visible && !Settings.canDrawOverlays(context))
            return "Allow JARVIS to display over other apps first, so it can open maps."
        val place = trip?.groupValues?.get(1) ?: near!!.groupValues[1].ifEmpty { near.groupValues[2] }
        val name = Uri.encode(place)
        val address = if (trip == null) "geo:0,0?q=$name" else when (trip.groupValues[2]) {
            "bike", "motorcycle", "scooter" -> "google.navigation:q=$name&mode=l"
            "foot", "walking" -> "google.navigation:q=$name&mode=w"
            "bus", "metro", "train", "public transport" ->
                "https://www.google.com/maps/dir/?api=1&destination=$name&travelmode=transit"
            else -> "google.navigation:q=$name&mode=d"
        }
        fun open(link: String) = context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return runCatching {
            runCatching { open(address) }.getOrElse { open("geo:0,0?q=$name") }
            Brain.handsOff = true
            if (trip == null) "Showing $place near you." else "Starting the route to $place."
        }.getOrElse { "No maps app could be opened." }
    }

    // ---------- app audit ----------

    private val sensitive = mapOf(
        Manifest.permission.READ_SMS to "SMS",
        Manifest.permission.READ_CALL_LOG to "call log",
        Manifest.permission.RECORD_AUDIO to "microphone",
        Manifest.permission.CAMERA to "camera",
        Manifest.permission.ACCESS_FINE_LOCATION to "location",
        Manifest.permission.READ_CONTACTS to "contacts"
    )

    private fun installer(packages: PackageManager, name: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) packages.getInstallSourceInfo(name).installingPackageName
        else @Suppress("DEPRECATION") packages.getInstallerPackageName(name)
    }.getOrNull()

    private fun granted(info: PackageInfo): List<String> {
        val asked = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags ?: return emptyList()
        return asked.indices.filter { flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
            .mapNotNull { sensitive[asked[it]] }
    }

    private fun audit(context: Context): String {
        val packages = context.packageManager
        val launchable = packages.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != context.packageName }
        val rows = launchable.mapNotNull { app ->
            val allowed = runCatching { granted(packages.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)) }
                .getOrDefault(emptyList())
            if (allowed.isEmpty()) return@mapNotNull null
            val outside = installer(packages, app.packageName) != "com.android.vending"
            Triple(outside, allowed.size,
                "${if (outside) "!" else "•"} ${packages.getApplicationLabel(app)}: ${allowed.joinToString()}" +
                    if (outside) " (not from Play Store)" else "")
        }.sortedWith(compareByDescending<Triple<Boolean, Int, String>> { it.first }.thenByDescending { it.second })
        return "APP AUDIT: ${launchable.size} apps checked\n" + rows.take(10).joinToString("\n") { it.third } +
            "\n\nRemove access you do not need in Settings > Apps. This is not a malware scan."
    }
}
