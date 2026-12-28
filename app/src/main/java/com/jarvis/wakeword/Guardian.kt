package com.jarvis.wakeword

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps JARVIS on until the user turns it off, and speaks up about things that matter.
 * Android can still stop any app, and does not let one restart the microphone from the
 * background, so in that case the user is asked to tap once.
 */
object Guardian {

    private const val EVERY = 15 * 60 * 1000L

    /** True while the listening service is alive. */
    @Volatile
    var running = false

    private fun store(context: Context) = context.getSharedPreferences("guardian", Context.MODE_PRIVATE)

    fun wanted(context: Context) = store(context).getBoolean("wanted", false)

    fun want(context: Context, on: Boolean) {
        store(context).edit().putBoolean("wanted", on).apply()
        if (on) schedule(context) else context.getSystemService(AlarmManager::class.java).cancel(alarm(context))
    }

    private fun alarm(context: Context) = PendingIntent.getBroadcast(
        context, 7500, Intent(context, GuardReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun schedule(context: Context) = context.getSystemService(AlarmManager::class.java)
        .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + EVERY, alarm(context))

    private fun once(context: Context, what: String): Boolean {
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        if (store(context).getString(what, "") == today) return false
        store(context).edit().putString(what, today).apply()
        return true
    }

    private fun alert(context: Context, id: Int, text: String, speak: (String) -> Unit) {
        Notify.show(context, id, "JARVIS alert", text)
        AgentBoard.set(context, "SENTINEL", "watching the phone", false, text)
        if (!Brain.prefs(context).getBoolean("quiet", false)) speak(text)
    }

    /** Watches while the service runs. Returns what stops the watching. */
    fun watch(context: Context, speak: (String) -> Unit): () -> Unit {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val battery = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                alert(app, 7501, "Battery is low. Please charge the phone.", speak)
            }
        }
        val installs = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.getBooleanExtra(Intent.EXTRA_REPLACING, false) != false) return
                val name = intent.data?.schemeSpecificPart ?: return
                val label = runCatching {
                    app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(name, 0)).toString()
                }.getOrDefault(name)
                alert(app, 7502, "A new app was installed: $label. If that was not you, check it.", speak)
            }
        }
        val added = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        val low = IntentFilter(Intent.ACTION_BATTERY_LOW)
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(battery, low, Context.RECEIVER_NOT_EXPORTED)
            app.registerReceiver(installs, added, Context.RECEIVER_NOT_EXPORTED)
        } else {
            app.registerReceiver(battery, low)
            app.registerReceiver(installs, added)
        }
        val check = object : Runnable {
            override fun run() {
                Thread {
                    runCatching {
                        if (Autopilot.freeGb(app) < 3 && once(app, "storage"))
                            alert(app, 7503, "Storage is almost full.", speak)
                        val score = Sentinel.score(app)
                        val before = store(app).getInt("score", score)
                        store(app).edit().putInt("score", score).apply()
                        if (score < before)
                            alert(app, 7504, "A security setting got weaker. Say: security check.", speak)
                    }
                }.start()
                main.postDelayed(this, EVERY)
            }
        }
        main.postDelayed(check, 60_000)
        return {
            main.removeCallbacks(check)
            runCatching { app.unregisterReceiver(battery) }
            runCatching { app.unregisterReceiver(installs) }
        }
    }
}

/** Checks every 15 minutes, and after a restart, that JARVIS is still on. */
class GuardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!Guardian.wanted(context)) return
        if (!Guardian.running) Notify.show(context, 7505, "JARVIS is not listening",
            "The phone stopped it. Tap once to resume.", Intent(context, HudActivity::class.java))
        Guardian.schedule(context)
    }
}
