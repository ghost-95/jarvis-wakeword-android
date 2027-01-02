package com.jarvis.wakeword

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.location.LocationManager
import android.view.View
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.random.Random

/** The sky behind the app: the time of day, and rain, snow or clouds when it is like that outside. */
class SceneView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dots = List(110) { floatArrayOf(Random.nextFloat(), Random.nextFloat(), 0.6f + Random.nextFloat()) }
    private var checked = 0L

    private fun enabled() = Brain.prefs(context).getBoolean("live_scene", true)

    /** Asks for the weather at most every 20 minutes, only if location is already allowed. */
    fun refresh() {
        invalidate()
        if (System.currentTimeMillis() - checked < 20 * 60_000L) return
        checked = System.currentTimeMillis()
        val allowed = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        Thread {
            runCatching {
                val manager = context.getSystemService(LocationManager::class.java)
                val at = manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
                    .maxByOrNull { it.time } ?: return@runCatching
                val address = "https://api.open-meteo.com/v1/forecast?current=weather_code,temperature_2m,relative_humidity_2m,wind_speed_10m" +
                    "&latitude=${"%.2f".format(java.util.Locale.US, at.latitude)}" +
                    "&longitude=${"%.2f".format(java.util.Locale.US, at.longitude)}"
                val connection = URL(address).openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                val now = JSONObject(text).getJSONObject("current")
                code = now.getInt("weather_code")
                val air = runCatching {
                    val quality = "https://air-quality-api.open-meteo.com/v1/air-quality?current=us_aqi" +
                        "&latitude=${"%.2f".format(java.util.Locale.US, at.latitude)}" +
                        "&longitude=${"%.2f".format(java.util.Locale.US, at.longitude)}"
                    val asked = URL(quality).openConnection() as HttpURLConnection
                    asked.connectTimeout = 8000
                    asked.readTimeout = 8000
                    JSONObject(asked.inputStream.bufferedReader().use { it.readText() })
                        .getJSONObject("current").getInt("us_aqi")
                }.getOrNull()
                reading = Reading(code, Math.round(now.getDouble("temperature_2m")).toInt(),
                    now.getInt("relative_humidity_2m"), Math.round(now.getDouble("wind_speed_10m")).toInt(), air)
                postInvalidate()
            }
        }.start()
    }

    override fun onDraw(canvas: Canvas) {
        if (!enabled()) return
        val sky = Style.sky(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        val weather = Style.weather(code)
        val w = width.toFloat()
        val h = height.toFloat()
        val top = when (sky) {
            Style.Sky.DAWN -> 0x66FF9E7A
            Style.Sky.DAY -> 0x554FB4FF
            Style.Sky.DUSK -> 0x66D0607A
            Style.Sky.NIGHT -> 0x55243A80
        }
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.7f, top, 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        if (weather == Style.Weather.CLOUD || weather == Style.Weather.FOG || weather == Style.Weather.STORM) {
            paint.color = 0x10C8D4E0
            dots.take(14).forEach { canvas.drawCircle(it[0] * w, it[1] * h * 0.3f, w * 0.05f * it[2], paint) }
        }
        val time = System.currentTimeMillis() % 1_000_000L / 1000f
        when (weather) {
            Style.Weather.RAIN, Style.Weather.STORM -> {
                paint.color = 0x88A8D8FF.toInt()
                paint.strokeWidth = 3f
                dots.forEach {
                    val x = it[0] * w
                    val y = (it[1] + time * 0.9f * it[2]) % 1f * h
                    canvas.drawLine(x, y, x - 5f, y + 34f * it[2], paint)
                }
                postInvalidateDelayed(40)
            }
            Style.Weather.SNOW -> {
                paint.color = 0xAAFFFFFF.toInt()
                dots.forEach { canvas.drawCircle(it[0] * w, (it[1] + time * 0.08f * it[2]) % 1f * h, 3f * it[2], paint) }
                postInvalidateDelayed(60)
            }
            else -> if (sky == Style.Sky.NIGHT && weather == Style.Weather.CLEAR) {
                paint.color = 0x99FFFFFF.toInt()
                dots.take(60).forEach { canvas.drawCircle(it[0] * w, it[1] * h * 0.6f, 1.6f * it[2], paint) }
            }
        }
    }

    /** The latest real reading, for the card on Home. */
    class Reading(val code: Int, val degrees: Int, val humidity: Int, val wind: Int, val air: Int?)

    companion object {
        @Volatile
        var reading: Reading? = null

        @Volatile
        private var code = 0
    }
}
