package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Live weather and air quality from Open-Meteo; navigation is handed to Google Maps. */
object Environment {

    fun handle(context: Context, message: String): Pair<String, String>? {
        val q = message.trim()
        val nav = Regex(
            "^(?:please )?(?:navigate to|directions to|route to|take me to|go to)\\\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(q)

        if (nav != null) {
            val destination = nav.groupValues[1].trim().trimEnd('.', '!', '?')
            if (destination.isBlank()) return "NAVIGATION" to "Tell me where you want to go."
            val uri = Uri.parse(
                "https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}&travelmode=driving"
            )
            return try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                Brain.handsOff = true
                "NAVIGATION" to "Opening Google Maps directions to $destination. Check the suggested route and traffic before starting."
            } catch (_: Exception) {
                "NAVIGATION" to "I could not open a navigation app on this phone."
            }
        }

        val weather = Regex(
            "\\\\b(weather|temperature|forecast|rain today|will it rain)\\\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(q)
        val air = Regex(
            "\\\\b(aqi|air quality|pollution|pm2\\\\.5|pm10)\\\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(q)

        if (!weather && !air) return null

        return try {
            val location = locate(context)
            val lat = "%.5f".format(java.util.Locale.US, location.latitude)
            val lon = "%.5f".format(java.util.Locale.US, location.longitude)
            val output = StringBuilder()
            output.append("Your phone's recent location: $lat, $lon.\\n")

            if (weather) {
                val data = get(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,relative_humidity_2m,apparent_temperature," +
                        "precipitation,weather_code,wind_speed_10m" +
                        "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                        "&forecast_days=1&timezone=auto"
                )
                val current = data.getJSONObject("current")
                val daily = data.optJSONObject("daily")
                output.append("WEATHER (live API response)\\n")
                output.append("Temperature: ${current.optString("temperature_2m")}°C. ")
                output.append("Feels like: ${current.optString("apparent_temperature")}°C.\\n")
                output.append("Conditions: ${condition(current.optInt("weather_code", -1))}.\\n")
                output.append("Humidity: ${current.optString("relative_humidity_2m")}%. ")
                output.append("Wind: ${current.optString("wind_speed_10m")} km/h. ")
                output.append("Precipitation: ${current.optString("precipitation")} mm.\\n")
                if (daily != null) {
                    output.append(
                        "Today's range: ${daily.optJSONArray("temperature_2m_min")?.optString(0)}–" +
                            "${daily.optJSONArray("temperature_2m_max")?.optString(0)}°C. "
                    )
                    output.append(
                        "Maximum rain probability: " +
                            "${daily.optJSONArray("precipitation_probability_max")?.optString(0)}%.\\n"
                    )
                }
                output.append("Weather observation time: ${current.optString("time")}.\\n")
            }

            if (air) {
                val data = get(
                    "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                        "&current=us_aqi,european_aqi,pm2_5,pm10,nitrogen_dioxide,ozone&timezone=auto"
                )
                val current = data.getJSONObject("current")
                val aqi = current.optInt("us_aqi", -1)
                output.append("AIR QUALITY (live API response)\\n")
                output.append("US AQI: ${if (aqi >= 0) aqi else "not available"}")
                if (aqi >= 0) output.append(" (${aqiLabel(aqi)})")
                output.append(".\\n")
                output.append("European AQI: ${current.optString("european_aqi")}. ")
                output.append("PM2.5: ${current.optString("pm2_5")} µg/m³. ")
                output.append("PM10: ${current.optString("pm10")} µg/m³.\\n")
                output.append("NO₂: ${current.optString("nitrogen_dioxide")} µg/m³. ")
                output.append("Ozone: ${current.optString("ozone")} µg/m³.\\n")
                output.append("AQI observation time: ${current.optString("time")}.\\n")
            }

            output.append("Location is based on the phone's last available location fix; verify it if you have moved recently.")
            "ENVIRONMENT" to output.toString()
        } catch (e: Exception) {
            "ENVIRONMENT" to (
                "I could not retrieve reliable live weather or air-quality data. " +
                    (e.message ?: "Check location permission and internet access.")
            )
        }
    }

    private fun locate(context: Context): Location {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        check(fine || coarse) { "Allow location access for accurate local weather and AQI." }

        val manager = context.getSystemService(LocationManager::class.java)
        val providers = manager.getProviders(true)
        check(providers.isNotEmpty()) { "Turn on the phone's location service." }

        if (Build.VERSION.SDK_INT >= 30) {
            providers.forEach { provider ->
                val value = AtomicReference<Location?>(null)
                val latch = CountDownLatch(1)
                runCatching {
                    manager.getCurrentLocation(
                        provider,
                        CancellationSignal(),
                        context.mainExecutor
                    ) {
                        value.set(it)
                        latch.countDown()
                    }
                    latch.await(5, TimeUnit.SECONDS)
                }
                value.get()?.let { return it }
            }
        }

        val cached = providers.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }

        check(cached != null) {
            "No phone location fix is available yet. Turn on location and try again."
        }
        check(System.currentTimeMillis() - cached.time < 30 * 60 * 1000L) {
            "The phone's location is too old. Open Maps once, then try again."
        }
        return cached
    }

    private fun get(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            check(code in 200..299) { "Weather service returned HTTP $code." }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun condition(code: Int) = when (code) {
        0 -> "Clear sky"
        1, 2 -> "Mainly clear / partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Rain showers"
        in 85..86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Condition code $code"
    }

    private fun aqiLabel(value: Int) = when {
        value <= 50 -> "Good"
        value <= 100 -> "Moderate"
        value <= 150 -> "Unhealthy for sensitive groups"
        value <= 200 -> "Unhealthy"
        value <= 300 -> "Very unhealthy"
        else -> "Hazardous"
    }
}
