package com.jarvis.wakeword

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import java.io.File
import java.util.Locale

/** Live location, only after you start it. Everything stays on this phone. */
object Tracker {
    @Volatile var running = false

    private fun store(context: Context) = context.getSharedPreferences("tracker", Context.MODE_PRIVATE)
    fun file(context: Context) = File(context.filesDir, "trip.txt")
    private fun points(context: Context) =
        runCatching { file(context).readLines().mapNotNull { Trail.read(it) } }.getOrDefault(emptyList())

    private fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun here(context: Context): Location? {
        if (!allowed(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 5 * 60_000 }
            .maxByOrNull { it.time }
    }

    private fun places(context: Context): List<Pair<String, Trail.Point>> =
        store(context).all.mapNotNull { (key, value) ->
            if (!key.startsWith("place:")) null
            else Trail.read(value.toString())?.let { key.removePrefix("place:") to it }
        }

    /** Called for every new position, to give reminders on arrival. */
    fun arrived(context: Context, at: Trail.Point) {
        for ((name, place) in places(context)) {
            val what = store(context).getString("remind:$name", null) ?: continue
            if (Trail.metres(at, place) > 150) continue
            if (Notify.show(context, 7700 + name.hashCode() % 100, "You reached $name", what))
                store(context).edit().remove("remind:$name").apply()
        }
    }

    fun handle(context: Context, message: String): String? = when (val ask = Trail.parse(message)) {
        null -> null
        Trail.Ask.Start -> when {
            !allowed(context) -> "Allow precise location for JARVIS in phone settings first, then say: start tracking."
            running -> "I am already tracking."
            runCatching { context.startForegroundService(Intent(context, TrackerService::class.java)) }.isFailure ->
                "Android did not let me start tracking. Open JARVIS and say it again."
            else -> {
                file(context).delete()
                "Tracking started. A notification stays visible. Say: stop tracking."
            }
        }
        Trail.Ask.Stop -> {
            context.stopService(Intent(context, TrackerService::class.java))
            "Tracking stopped. " + summary(context)
        }
        Trail.Ask.Summary -> summary(context)
        Trail.Ask.Erase -> {
            file(context).delete()
            "Your trip history is deleted."
        }
        Trail.Ask.Places -> places(context).joinToString("\n") { (name, _) ->
            "• $name" + (store(context).getString("remind:$name", null)?.let { ": remind you to $it" } ?: "")
        }.ifEmpty { "No places are saved. Say: save this place as home." }
        is Trail.Ask.Save -> here(context)?.let {
            store(context).edit()
                .putString("place:${ask.name}", Trail.write(Trail.Point(it.latitude, it.longitude, it.time))).apply()
            "Saved this spot as ${ask.name}."
        } ?: "I do not have a fresh position. Turn on GPS, say start tracking, wait a minute and try again."
        is Trail.Ask.Forget -> {
            store(context).edit().remove("place:${ask.name}").remove("remind:${ask.name}").apply()
            "Forgot ${ask.name}."
        }
        is Trail.Ask.Remind -> if (places(context).none { it.first == ask.place })
            "I do not know ${ask.place} yet. Go there and say: save this place as ${ask.place}."
        else {
            store(context).edit().putString("remind:${ask.place}", ask.what).apply()
            "I will remind you to ${ask.what} at ${ask.place}." +
                if (running) "" else " Say start tracking, or I cannot notice you arriving."
        }
    }

    private fun summary(context: Context): String {
        val all = points(context)
        if (all.size < 2) return "There is no trip recorded yet."
        val minutes = (all.last().at - all.first().at) / 60_000
        val last = all.last()
        return String.format(Locale.US, "Distance %.2f km in %d minutes.", Trail.length(all) / 1000, minutes) +
            "\nLast position: https://maps.google.com/?q=${last.lat},${last.lon}"
    }
}

class TrackerService : Service(), LocationListener {
    private val manager by lazy { getSystemService(LocationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        val channels = getSystemService(NotificationManager::class.java)
        channels.createNotificationChannel(
            NotificationChannel("tracking", "Location tracking", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 7600, Intent(this, TrackerService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE
        )
        val note = Notification.Builder(this, "tracking")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("JARVIS is tracking your location")
            .setContentText("Saved only on this phone")
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(7600, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(7600, note)
            manager.removeUpdates(this)
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER))
                if (manager.isProviderEnabled(provider)) manager.requestLocationUpdates(provider, 10_000L, 15f, this)
            Tracker.running = true
        } catch (e: Exception) {
            FaultLog.add(this, "Location tracking", e.message)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onLocationChanged(location: Location) {
        // Rough fixes would add distance that was never travelled
        if (location.hasAccuracy() && location.accuracy > 60) return
        val point = Trail.Point(location.latitude, location.longitude, System.currentTimeMillis())
        val file = Tracker.file(this)
        if (file.length() < 2_000_000) file.appendText(Trail.write(point) + "\n")
        Tracker.arrived(this, point)
    }

    @Deprecated("Needed on Android 9 and older")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onDestroy() {
        runCatching { manager.removeUpdates(this) }
        Tracker.running = false
        super.onDestroy()
    }
}
