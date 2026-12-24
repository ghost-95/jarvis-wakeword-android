package com.jarvis.wakeword

import android.Manifest
import android.app.Dialog
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray

/**
 * One ability. To connect a new module, add one Agent to [Agents.all].
 * [command] is sent to Brain like a typed message. [figure] must be a real value.
 */
class Agent(
    val name: String,
    val role: String,
    val color: Int,
    val command: String,
    val figureLabel: String,
    val figure: (Context) -> String
)

object Agents {

    private fun saved(context: Context, key: String) =
        !Brain.prefs(context).getString(key, "").isNullOrBlank()

    val all = listOf(
        Agent("CORE", "Diagnostics", Color.rgb(60, 220, 230), "run diagnostics",
            "Gemini key") { if (saved(it, "gemini")) "SAVED" else "MISSING" },
        Agent("MEMORY", "What I remember", Color.rgb(176, 124, 255), "show my saved memories",
            "saved memories") { Memory.get(it).all().size.toString() },
        Agent("SCOUT", "Web search", Color.rgb(90, 160, 255), "latest news about technology in India",
            "Tavily key") { if (saved(it, "tavily")) "SAVED" else "MISSING" },
        Agent("CHRONOS", "Reminders", Color.rgb(255, 190, 70), "show my reminders",
            "pending reminders") {
            JSONArray(Brain.prefs(it).getString("reminders", "[]")).length().toString()
        },
        Agent("DEVICE", "Phone control", Color.rgb(90, 230, 140), "what is my battery level",
            "battery") {
            val battery = it.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            "${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"
        },
        Agent("BRIEF", "Daily briefing", Color.rgb(255, 120, 100), "brief me",
            "history lines") { Brain.log.size.toString() }
    )

    /** Real checks only. */
    fun checks(context: Context): List<Pair<String, Boolean>> = listOf(
        "Microphone permission" to (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED),
        "Speech recognition" to SpeechRecognizer.isRecognitionAvailable(context),
        "Notifications" to context.getSystemService(NotificationManager::class.java)
            .areNotificationsEnabled(),
        "Display over other apps" to Settings.canDrawOverlays(context),
        "Gemini key saved" to saved(context, "gemini"),
        "Tavily key saved" to saved(context, "tavily")
    )
}

/** Full-screen agent console. */
class AgentHub(context: Context, private val onRun: (String) -> Unit) :
    Dialog(context, android.R.style.Theme_Material_NoActionBar) {

    private lateinit var orb: OrbView
    private lateinit var name: TextView
    private lateinit var role: TextView
    private lateinit var figure: TextView
    private lateinit var report: LinearLayout
    private val chips = mutableListOf<TextView>()
    private var selected = Agents.all.first()
    private var checkRun = 0

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float, color: Int = Color.rgb(220, 235, 248)) =
        TextView(context).apply {
            text = value
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(color)
        }

    private fun box(fill: Int, line: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(18).toFloat()
        setStroke(dp(1), line)
    }

    private fun button(value: String, action: () -> Unit) = label(value, 14f).apply {
        background = box(Color.rgb(17, 29, 43), Color.rgb(35, 73, 96))
        setOnClickListener { action() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 11, 20))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            fitsSystemWindows = true
        }

        val row = LinearLayout(context)
        Agents.all.forEach { agent ->
            val chip = label(agent.name, 12f).apply {
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { select(agent) }
            }
            chips.add(chip)
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(7) })
        }
        root.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })

        orb = OrbView(context)
        root.addView(orb, LinearLayout.LayoutParams(-1, 0, 1.2f))

        name = label("", 24f).apply { letterSpacing = 0.3f }
        role = label("", 12f, Color.rgb(145, 169, 190))
        figure = label("", 18f).apply { setPadding(0, dp(10), 0, dp(10)) }
        root.addView(name)
        root.addView(role)
        root.addView(figure)

        report = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            ScrollView(context).apply { addView(report) },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        val controls = LinearLayout(context)
        fun add(view: TextView) = controls.addView(
            view, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
        )
        add(button("Run agent") {
            dismiss()
            onRun(selected.command)
        })
        add(button("System check") { systemCheck() })
        add(button("Close") { dismiss() })
        root.addView(controls)

        setContentView(root)
        select(selected)
    }

    private fun select(agent: Agent) {
        selected = agent
        checkRun++
        orb.tint = agent.color
        orb.setMode(WakeWordService.STATE_STANDBY)
        name.text = agent.name
        name.setTextColor(agent.color)
        role.text = agent.role
        val value = runCatching { agent.figure(context) }.getOrDefault("UNAVAILABLE")
        figure.text = "$value  ·  ${agent.figureLabel}"
        report.removeAllViews()
        chips.forEachIndexed { index, chip ->
            val on = Agents.all[index] === agent
            chip.background = box(
                Color.rgb(13, 27, 41), if (on) agent.color else Color.rgb(35, 55, 72)
            )
        }
    }

    private fun systemCheck() {
        val run = ++checkRun
        report.removeAllViews()
        orb.setMode(WakeWordService.STATE_THINKING)
        val results = Agents.checks(context)
        fun show(index: Int) {
            if (run != checkRun || !isShowing) return
            if (index == results.size) {
                val passed = results.count { it.second }
                report.addView(label("$passed of ${results.size} checks passed", 15f))
                orb.setMode(WakeWordService.STATE_STANDBY)
                return
            }
            val (title, ok) = results[index]
            report.addView(label(
                "${if (ok) "✓" else "✕"}  $title", 14f,
                if (ok) Color.rgb(90, 230, 170) else Color.rgb(255, 130, 115)
            ))
            report.postDelayed({ show(index + 1) }, 220)
        }
        show(0)
    }
}
