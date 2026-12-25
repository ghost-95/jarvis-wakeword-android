package com.jarvis.wakeword

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The dashboard on the HOME tab: live figures and quick actions. */
object HomePanel {

    val themes = mapOf(
        "blue" to 0x55C8E6, "gold" to 0xF2C14E, "red" to 0xFF5A5F,
        "green" to 0x5AE6A0, "purple" to 0xB07CFF
    )

    fun accent(context: Context) =
        themes[Brain.prefs(context).getString("theme", "blue")] ?: themes.getValue("blue")

    fun build(context: Context, run: (String) -> Unit): View {
        val accent = accent(context)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        fun card(top: String, bottom: String, command: String, big: Boolean) = TextView(context).apply {
            text = "$top\n$bottom"
            textSize = if (big) 15f else 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.25f)
            setPadding(dp(6), dp(if (big) 14 else 10), dp(6), dp(if (big) 14 else 10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf((0x2E shl 24) or accent, 0xCC0A1422.toInt())
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), (0x77 shl 24) or accent)
            }
            setOnClickListener {
                animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    run(command)
                }.start()
            }
        }

        val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun row(cards: List<View>) {
            val line = LinearLayout(context)
            cards.forEach {
                line.addView(it, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            panel.addView(line, LinearLayout.LayoutParams(-1, -2))
        }

        val prefs = Brain.prefs(context)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val ledger = JSONArray(prefs.getString("ledger", "[]"))
        var sales = 0.0
        for (i in 0 until ledger.length()) {
            val entry = ledger.getJSONObject(i)
            if (entry.getString("kind") == "sale" && entry.getString("day") == today) {
                sales += entry.getDouble("amount")
            }
        }
        val reminders = JSONArray(prefs.getString("reminders", "[]")).length()
        val battery = context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

        row(listOf(
            card("${Extras.tasks(context).size}", "TASKS", "show tasks", true),
            card("$reminders", "REMINDERS", "show my reminders", true)
        ))
        row(listOf(
            card("₹%.0f".format(sales), "SALES TODAY", "business summary", true),
            card("$battery%", "BATTERY", "phone report", true)
        ))
        row(listOf(
            card("☀", "Brief me", "brief me", false),
            card("⌖", "Locate", "locate me", false),
            card("✎", "Notes", "show notes", false)
        ))
        row(listOf(
            card("☑", "Shopping", "shopping list", false),
            card("✦", "Habits", "my habits", false),
            card("▦", "Products", "show catalogue", false)
        ))

        for (i in 0 until panel.childCount) {
            panel.getChildAt(i).apply {
                alpha = 0f
                translationY = dp(24).toFloat()
                animate().alpha(1f).translationY(0f).setStartDelay(i * 70L).setDuration(320)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        return panel
    }
}
