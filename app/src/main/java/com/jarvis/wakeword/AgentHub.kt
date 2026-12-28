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
import android.widget.EditText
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
    val example: String,
    val figureLabel: String,
    /** Set for agents answered by Gemini with their own instruction. */
    val prompt: String = "",
    val figure: (Context) -> String
)

object Agents {

    private fun saved(context: Context, key: String) =
        !Brain.prefs(context).getString(key, "").isNullOrBlank()

    val all = listOf(
        Agent("CORE", "Diagnostics", Color.rgb(60, 220, 230), "run diagnostics",
            "Ask anything",
            "Gemini key") { if (saved(it, "gemini")) "SAVED" else "MISSING" },
        Agent("MEMORY", "What I remember", Color.rgb(176, 124, 255), "show my saved memories",
            "remember that I like tea",
            "saved memories") { Memory.get(it).all().size.toString() },
        Agent("SCOUT", "Web search", Color.rgb(90, 160, 255), "latest news about technology in India",
            "What should I search for?",
            "Tavily key") { if (saved(it, "tavily")) "SAVED" else "MISSING" },
        Agent("CHRONOS", "Reminders", Color.rgb(255, 190, 70), "show my reminders",
            "remind me in 10 minutes to drink water",
            "pending reminders") {
            JSONArray(Brain.prefs(it).getString("reminders", "[]")).length().toString()
        },
        Agent("DEVICE", "Phone control", Color.rgb(90, 230, 140), "what is my battery level",
            "torch on",
            "battery") {
            val battery = it.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            "${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"
        },
        Agent("SENTINEL", "Device security", Color.rgb(100, 220, 170),
            "security check", "Run a security check",
            "security score") { "${Sentinel.score(it)}/100" },
        Agent("BRIEF", "Daily briefing", Color.rgb(255, 120, 100), "brief me",
            "brief me",
            "history lines") { Brain.log.size.toString() },
        Agent("MUSIC", "Songs and videos", Color.rgb(255, 90, 90), "",
            "Song or video name",
            "Tavily key") { if (saved(it, "tavily")) "SAVED" else "MISSING" },
        Agent("LOCATE", "Location", Color.rgb(80, 200, 255), "where am i",
            "where am i",
            "saved places") { c -> Brain.prefs(c).all.keys.count { it.startsWith("place_") }.toString() },
        Agent("BUSINESS", "Sales and expenses", Color.rgb(255, 210, 90), "business summary",
            "sale 500 for tea",
            "entries") { JSONArray(Brain.prefs(it).getString("ledger", "[]")).length().toString() },
        Agent("CREATOR", "Instagram posts", Color.rgb(230, 100, 220), "",
            "make an instagram post about my shop",
            "Gemini key") { if (saved(it, "gemini")) "SAVED" else "MISSING" },
        specialist("VISION", "Photo analysis", Color.rgb(255, 110, 190), "@camera",
            "Take a photo, then ask about it",
            "Explain what is asked about the image or scene: "),
        specialist("FILES", "Images, PDFs and text", Color.rgb(200, 210, 90), "@file",
            "Attach a file, then ask about it",
            "Work with the user's document as asked: "),
        specialist("LINGUA", "Translator", Color.rgb(120, 220, 255), "",
            "Good morning, in Hindi",
            "Translate as requested, with pronunciation if useful: "),
        specialist("PLANNER", "Plans and goals", Color.rgb(255, 150, 70), "",
            "Plan my study week",
            "Make a short step by step plan with risks for: "),
        specialist("CODER", "Programming help", Color.rgb(110, 255, 170), "",
            "A Python script to rename files",
            "Help with this programming task. Code may be long: "),
        specialist("TUTOR", "Learning", Color.rgb(255, 215, 110), "",
            "Teach me fractions",
            "Teach this simply, then ask one practice question: "),
        specialist("COACH", "Reply drafting", Color.rgb(255, 140, 140), "",
            "Reply to: are you free tonight?",
            "Draft a reply or give communication advice. Never claim it was sent: ")
    )

    private fun specialist(
        name: String, role: String, color: Int, command: String, example: String, prompt: String
    ) = Agent(name, role, color, command, example, "Gemini key", prompt) {
        if (saved(it, "gemini")) "SAVED" else "MISSING"
    }

    fun byName(name: String) = all.first { it.name == name }

    private const val NAMES =
        "core|memory|scout|chronos|device|brief|vision|files|lingua|planner|coder|tutor|coach|music|kronos|lingo"

    private val addressed = Regex(
        "^(?:(?:hey |ask )($NAMES)\\b|($NAMES)(?: agent\\b|[,:]))[,:]?\\s*(.+)",
        RegexOption.IGNORE_CASE
    )

    /** "Scout, electric cars" or "ask Scout electric cars" gives ("SCOUT", "electric cars"). */
    fun route(message: String): Pair<String?, String> {
        val match = addressed.find(message.trim()) ?: return null to message
        val heard = match.groupValues[1].ifEmpty { match.groupValues[2] }.uppercase()
        // Common speech recognition spellings
        val name = when (heard) {
            "KRONOS" -> "CHRONOS"
            "LINGO" -> "LINGUA"
            else -> heard
        }
        val rest = match.groupValues[3]
        return name to when (name) {
            "SCOUT" -> "search $rest"
            "MUSIC" -> "play $rest"
            else -> rest
        }
    }

    /**
     * Intent-based specialist routing.
     * Multiple matching signals increase confidence.
     * Ties remain with CORE instead of guessing.
     */
    private val topicRules = listOf(
        "LINGUA" to listOf(
            Regex("\\b(translate|translation|translator|pronunciation)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(how (do|would) (i|you) say|meaning of .+ in (hindi|english))\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(hindi mein|english mein|hindi me|english me|kaise bolte|anuvaad|anuvad|iska matlab)\\b", RegexOption.IGNORE_CASE)
        ),
        "COACH" to listOf(
            Regex("\\b(reply to|what should i say|respond to|what do i reply)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(draft|write|compose) (a )?(message|reply|response|email)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(kya jawab doon|kya reply karun|jawab likho|message ka reply|reply bana do)\\b", RegexOption.IGNORE_CASE)
        ),
        "CODER" to listOf(
            Regex("\\b(code|coding|program|programming|debug|debugging|compile|compiler)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(python|kotlin|javascript|java|gradle|sql|stack trace)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(api|function|class|script|software|app build|build apk)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(error|exception|crash|bug)\\b.{0,50}\\b(fix|solve|debug|code|build)\\b", RegexOption.IGNORE_CASE)
        ),
        "TUTOR" to listOf(
            Regex("\\b(teach me|help me learn|quiz me|practice question|lesson)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(explain|understand|learn)\\b.{0,60}\\b(concept|topic|how|why|what)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(how does .+ work|why does .+ happen)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(samjhao|samjha do|sikhao|mujhe sikhao|quiz lo)\\b", RegexOption.IGNORE_CASE)
        ),
        "PLANNER" to listOf(
            Regex("\\b(roadmap|study schedule|action plan|project plan|weekly plan|milestones)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(plan|organize|schedule)\\b.{0,60}\\b(project|week|study|work|goal|routine)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(strategy|time table|timetable|yojana|plan banao|schedule banao)\\b", RegexOption.IGNORE_CASE)
        )
    )

    /** Select only when one specialist has a clear signal advantage. */
    fun classify(message: String): Agent? {
        val scores = topicRules.map { (name, rules) ->
            name to rules.count { it.containsMatchIn(message) }
        }.sortedByDescending { it.second }

        if (scores.isEmpty() || scores[0].second == 0) return null

        if (scores.size > 1 && scores[0].second == scores[1].second) {
            return null
        }

        return byName(scores[0].first)
    }

    /** Real checks only. */
    fun checks(context: Context): List<Pair<String, Boolean>> = listOf(
        "Microphone permission" to (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED),
        "Speech recognition" to SpeechRecognizer.isRecognitionAvailable(context),
        "Notifications" to context.getSystemService(NotificationManager::class.java)
            .areNotificationsEnabled(),
        "Display over other apps" to Settings.canDrawOverlays(context),
        "Gemini key saved" to saved(context, "gemini"),
        "Tavily key saved" to saved(context, "tavily"),
        "Full-screen alerts" to CallActivity.allowed(context)
    )
}

/** Full-screen agent console. */
class AgentHub(
    context: Context,
    start: String = "CORE",
    private val onRun: (String) -> Unit
) :
    Dialog(context, android.R.style.Theme_Material_NoActionBar) {

    private lateinit var orb: OrbView
    private lateinit var name: TextView
    private lateinit var role: TextView
    private lateinit var figure: TextView
    private lateinit var report: LinearLayout
    private lateinit var ask: EditText
    private val chips = mutableListOf<TextView>()
    private var selected = Agents.byName(start)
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
            background = HudBackground(resources.displayMetrics.density)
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

        ask = EditText(context).apply {
            textSize = 15f
            maxLines = 3
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(120, 149, 172))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = box(Color.rgb(13, 27, 41), Color.rgb(35, 73, 96))
        }
        root.addView(ask, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val controls = LinearLayout(context)
        fun add(view: TextView) = controls.addView(
            view, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
        )
        add(button("Run agent") {
            val typed = ask.text.toString().trim()
            val agent = selected
            val message = when {
                agent.command.startsWith("@") -> agent.command
                typed.isEmpty() -> agent.command
                agent.name == "SCOUT" -> "search $typed"
                agent.name == "MUSIC" -> "play $typed"
                agent.prompt.isNotEmpty() -> "ask ${agent.name} $typed"
                else -> typed
            }
            if (message.isEmpty()) {
                ask.error = "Type a request first"
            } else {
                dismiss()
                onRun(message)
            }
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
        ask.hint = agent.example
        val value = runCatching { agent.figure(context) }.getOrDefault("UNAVAILABLE")
        figure.text = "$value  ·  ${agent.figureLabel}"
        report.removeAllViews()
        Brain.lastAnswers[agent.name]?.let {
            report.addView(label("Last answer\n$it", 13f, Color.rgb(170, 195, 215)))
        }
        orb.scaleX = 0.7f
        orb.scaleY = 0.7f
        orb.animate().scaleX(1f).scaleY(1f).setDuration(350).start()
        listOf<android.view.View>(name, role, figure, report).forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationX = 60f
            view.animate().alpha(1f).translationX(0f).setStartDelay(index * 60L).setDuration(250).start()
        }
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
