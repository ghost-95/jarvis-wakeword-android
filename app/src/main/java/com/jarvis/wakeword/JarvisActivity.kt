package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.sin

private const val INK = 0xFF0B0D12.toInt()
private const val CARD = 0xFF151922.toInt()
private const val LINE = 0xFF252B38.toInt()
private const val TEXT = 0xFFF2F4F8.toInt()
private const val SOFT = 0xFF9AA3B5.toInt()
private const val ACCENT = 0xFF7C9CFF.toInt()
private const val GOOD = 0xFF4ADE9B.toInt()
private const val WARN = 0xFFFFC266.toInt()
private const val BAD = 0xFFFF6B7A.toInt()

private fun levelColor(level: Int) = when (level) { Startup.OK -> GOOD; Startup.LIMITED -> WARN; else -> BAD }

/** The spinning core: one arc for each agent, coloured as that agent is checked. */
class SpinView(context: Context) : View(context) {

    var segments = IntArray(Agents.all.size) { LINE }
    var fast = true
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f * 0.82f
        val speed = if (fast) 140f else 14f

        paint.style = Paint.Style.FILL
        val pulse = 0.5f + 0.06f * sin(time * if (fast) 6f else 2f)
        paint.shader = RadialGradient(cx, cy, r * pulse, intArrayOf(Color.WHITE, ACCENT, 0), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * pulse, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = r * 0.07f
        box.set(cx - r, cy - r, cx + r, cy + r)
        val step = 360f / segments.size
        segments.forEachIndexed { i, color ->
            paint.color = color
            canvas.drawArc(box, time * speed + i * step, step * 0.62f, false, paint)
        }
        paint.strokeWidth = r * 0.025f
        paint.color = ACCENT
        box.inset(r * 0.2f, r * 0.2f)
        canvas.drawArc(box, -time * speed * 1.4f, 120f, false, paint)
        canvas.drawArc(box, -time * speed * 1.4f + 180, 60f, false, paint)
        postInvalidateDelayed(if (fast) 16 else 50)
    }
}

/** The app's home: startup check, greeting, ideas and every agent sorted into tabs. */
class JarvisActivity : Activity() {

    companion object {
        var visible = false
        private var report: Startup.Report? = null
        private var greeting = ""
        private var bootedAt = 0L
        private val TABS = listOf("Home", "Daily", "Learn", "Business", "System")
        private val MARKS = listOf("◎", "◷", "✦", "◈", "⚙")
        private val GROUPS = mapOf(
            "Daily" to listOf("CHRONOS", "BRIEF", "MEMORY", "PLANNER", "COACH", "MUSIC", "LOCATE"),
            "Learn" to listOf("SCOUT", "TUTOR", "LINGUA", "CODER", "VISION", "FILES"),
            "Business" to listOf("BUSINESS", "CREATOR"),
            "System" to listOf("CORE", "DEVICE")
        )
    }

    private var tab = "Home"
    private val main = Handler(Looper.getMainLooper())
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var nav: LinearLayout
    private lateinit var root: FrameLayout
    private var orb: SpinView? = null
    private var answer = ""
    private var working = false
    private var voiceLine = ""
    private var checking = false

    private val voice = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(WakeWordService.EXTRA_STATE) ?: return
            val words = intent.getStringExtra(WakeWordService.EXTRA_TEXT).orEmpty()
            orb?.fast = state == WakeWordService.STATE_THINKING || state == WakeWordService.STATE_SPEAKING
            val line = if (words.isBlank()) state else "$state · ${words.take(140)}"
            if (line != voiceLine) { voiceLine = line; if (tab == "Home") render() }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(value: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun round(fill: Int, radius: Int = 20, border: Int = fill) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), border)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun card(vararg views: View) = column().apply {
        background = round(CARD, 20, LINE)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        views.forEach { addView(it) }
    }

    private fun add(view: View, top: Int = 12) =
        body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })

    private fun title(value: String) = add(text(value, 13f, SOFT, true), 22)

    private fun button(label: String, main: Boolean = false, click: () -> Unit) = text(label, 13f, if (main) INK else TEXT, true).apply {
        gravity = Gravity.CENTER
        background = round(if (main) ACCENT else LINE, 14)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        setOnClickListener { click() }
    }

    private fun buttons(vararg items: View) = LinearLayout(this).apply {
        setPadding(0, dp(12), 0, 0)
        items.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
    }

    private fun row(name: String, note: String, dot: Int, click: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = round(CARD, 18, LINE)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(View(context).apply { background = round(dot, 6) }, LinearLayout.LayoutParams(dp(9), dp(9)))
        addView(column().apply {
            addView(text(name, 15f, TEXT, true))
            addView(text(note, 12f, SOFT))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        addView(text("›", 22f, SOFT))
        setOnClickListener { click() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Brain.load(applicationContext)
        tab = state?.getString("tab") ?: "Home"
        window.statusBarColor = INK
        window.navigationBarColor = INK

        body = column().apply { setPadding(dp(18), dp(8), dp(18), dp(24)) }
        scroll = ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false }
        input = EditText(this).apply {
            hint = "Tell JARVIS what to do"
            textSize = 15f
            setSingleLine(true)
            setTextColor(TEXT)
            setHintTextColor(SOFT)
            background = round(CARD, 26, LINE)
            setPadding(dp(18), dp(13), dp(18), dp(13))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> submit(); true }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(6))
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Send", false) { submit() }, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(8) })
            addView(button("Talk", true) { listen(WakeWordService.ACTION_TALK) },
                LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(8) })
        }
        nav = LinearLayout(this).apply { setPadding(dp(6), dp(4), dp(6), dp(8)) }
        root = FrameLayout(this).apply {
            setBackgroundColor(INK)
            fitsSystemWindows = true
            addView(column().apply {
                addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(bar)
                addView(nav)
            })
        }
        setContentView(root)
        render()
    }

    // ---------- startup ----------

    private fun boot() {
        checking = true
        val cover = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(INK)
            isClickable = true
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        val core = SpinView(this)
        val status = text("Starting up", 20f, TEXT, true).apply { gravity = Gravity.CENTER }
        val log = text("", 13f, SOFT).apply { gravity = Gravity.CENTER }
        cover.addView(core, LinearLayout.LayoutParams(dp(230), dp(230)))
        cover.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })
        cover.addView(log, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        root.addView(cover)

        Thread {
            val result = Startup.run(applicationContext)
            val words = Startup.greeting(applicationContext, result)
            main.post {
                if (isDestroyed) return@post
                val colors = IntArray(result.agents.size) { LINE }
                val lines = ArrayList<String>()
                fun step(i: Int) {
                    if (isDestroyed) return
                    if (i < result.agents.size) {
                        val check = result.agents[i]
                        colors[i] = levelColor(check.level)
                        core.segments = colors.copyOf()
                        status.text = "Checking ${check.name.lowercase()}"
                        lines.add("${check.name}  ·  ${check.note}")
                        log.text = lines.takeLast(5).joinToString("\n")
                        main.postDelayed({ step(i + 1) }, 110)
                        return
                    }
                    report = result
                    bootedAt = SystemClock.elapsedRealtime()
                    greeting = words
                    checking = false
                    core.fast = false
                    status.text = if (result.problems.isEmpty()) "Everything is working" else "${result.problems.size} to look at"
                    log.text = words
                    render()
                    speak(words) { standby() }
                    fun close() { if (cover.parent != null) { root.removeView(cover); askPermissions() } }
                    cover.setOnClickListener { close() }
                    main.postDelayed({ close() }, 4500)
                }
                step(0)
            }
        }.start()
    }

    private fun recheck() {
        report = null
        boot()
    }

    private fun askPermissions() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CALENDAR,
            Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val prefs = Brain.prefs(this)
        if (missing.isNotEmpty() && !prefs.getBoolean("asked_home", false)) {
            prefs.edit().putBoolean("asked_home", true).apply()
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    // ---------- voice and commands ----------

    private fun speak(words: String, done: () -> Unit = {}) {
        if (Providers.voiceReady(this)) Providers.speak(this, words, { done() }, { done() }) else done()
    }

    /** Wait for "Hey JARVIS" once the greeting is over. */
    private fun standby() {
        if (visible && Brain.prefs(this).getBoolean("auto_listen", true) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) listen(WakeWordService.ACTION_STANDBY)
    }

    private fun listen(action: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (action == WakeWordService.ACTION_TALK) Providers.stop()
        runCatching { startForegroundService(Intent(this, WakeWordService::class.java).setAction(action)) }
    }

    private fun submit() {
        val words = input.text.toString().trim()
        if (words.isEmpty()) return
        input.setText("")
        command(words)
    }

    private fun command(words: String) {
        if (working) return
        working = true
        answer = "Working on: $words"
        tab = "Home"
        Providers.stop()
        render()
        scroll.scrollTo(0, 0)
        Thread {
            val reply = try { Brain.reply(applicationContext, words) } catch (e: Exception) { "Something went wrong: ${e.message}" }
            main.post {
                working = false
                answer = reply
                if (!isDestroyed) { render(); speak(reply) }
            }
        }.start()
    }

    private fun fill(start: String) {
        input.setText(start)
        input.setSelection(start.length)
        input.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, 0)
    }

    private fun screen(type: Class<out Activity>, action: String? = null) =
        startActivity(Intent(this, type).apply { if (action != null) putExtra("action", action) })

    // ---------- screens ----------

    private fun render() {
        body.removeAllViews()
        orb = null
        when (tab) {
            "Home" -> home()
            else -> group(tab)
        }
        nav.removeAllViews()
        TABS.forEachIndexed { i, name ->
            val on = name == tab
            nav.addView(text("${MARKS[i]}\n$name", 12f, if (on) ACCENT else SOFT, on).apply {
                gravity = Gravity.CENTER
                background = round(if (on) CARD else INK, 16)
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { tab = name; render(); scroll.scrollTo(0, 0) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun home() {
        val result = report
        val core = SpinView(this).apply {
            fast = working || checking
            result?.let { r -> segments = IntArray(r.agents.size) { levelColor(r.agents[it].level) } }
            setOnClickListener { listen(WakeWordService.ACTION_TALK) }
        }
        orb = core
        body.addView(core, LinearLayout.LayoutParams(-1, dp(170)).apply { topMargin = dp(8) })
        add(text(greeting.ifEmpty { "Checking your systems…" }, 19f, TEXT, true).apply { gravity = Gravity.CENTER }, 8)
        if (voiceLine.isNotEmpty()) add(text(voiceLine, 12f, SOFT).apply { gravity = Gravity.CENTER }, 8)

        if (answer.isNotEmpty()) add(card(text(answer, 15f).apply { setTextIsSelectable(true) }), 18)
        permission()

        val ideas = Team.pending(this)
        val problems = result?.problems.orEmpty()
        title("IDEAS FOR YOU")
        ideas.takeLast(3).forEach { idea ->
            val id = idea.optLong("id")
            fun decide(yes: Boolean) { answer = Team.decide(this, id, yes); render() }
            add(card(text(Team.describe(idea), 14f),
                buttons(button("Approve", true) { decide(true) }, button("Not now") { decide(false) })), 8)
        }
        suggestions().forEach { (words, label, run) ->
            add(card(text(words, 14f), buttons(button(label, false, run))), 8)
        }
        add(button("Think of new ideas") { command("find improvements") }, 10)

        if (problems.isNotEmpty()) {
            title("NEEDS ATTENTION")
            problems.take(5).forEach { check -> add(row(check.name, check.note, levelColor(check.level)) { fix(check) }, 8) }
        }

        title("TODAY")
        val events = Startup.today(this)
        add(card(text(events.joinToString("\n").ifEmpty { "Nothing else scheduled today." }, 14f, if (events.isEmpty()) SOFT else TEXT)), 8)

        val recent = Brain.log.takeLast(4).joinToString("\n\n") { it.substringBefore('\u0002').take(220) }
        if (recent.isNotEmpty()) {
            title("RECENT CONVERSATION")
            add(card(text(recent, 13f, SOFT)).apply { setOnClickListener { screen(ChatActivity::class.java) } }, 8)
        }
    }

    private fun suggestions(): List<Triple<String, String, () -> Unit>> {
        val list = ArrayList<Triple<String, String, () -> Unit>>()
        if (!Autopilot.on(this)) list.add(Triple("I can keep working in the background and suggest improvements.", "Turn on autopilot")
            { Autopilot.set(this, true); recheck() })
        if (Skills.watched(this).isEmpty()) list.add(Triple("Name a stock and I will alert you to its new filings.", "Track a stock")
            { fill("track stock ") })
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (hour in 5..11) list.add(Triple("Start the day with your briefing.", "Brief me") { command("brief me") })
        if (hour >= 18) list.add(Triple("Shall I review what got done today?", "Review my day") { command("review my day") })
        return list.take(2)
    }

    private fun permission() {
        val task = Missions.needingPermission(this) ?: return
        val ticket = Missions.ticket(task)
        val id = task.getLong("id")
        add(card(text("Permission needed", 13f, WARN, true), text("${task.optString("goal")}\n\n${Missions.plan(task)}", 14f),
            buttons(button("Allow", true) { Missions.allow(this, id, ticket); render() },
                button("Deny") { Missions.deny(this, id); render() })), 18)
    }

    private fun fix(check: Startup.Check) {
        when {
            check.name == "Fish voice" -> screen(KeysActivity::class.java)
            check.name == "Gemini brain" || "key" in check.note -> screen(ChatActivity::class.java, "@settings")
            check.name == "Background autopilot" -> { Autopilot.set(this, true); recheck() }
            else -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:$packageName")))
        }
    }

    private fun agent(name: String) {
        val agent = Agents.byName(name)
        val check = report?.agents?.firstOrNull { it.name == name }
        add(row(name.lowercase().replaceFirstChar { it.uppercase() }, "${agent.role} · ${check?.note ?: "not checked"}",
            levelColor(check?.level ?: Startup.LIMITED)) {
            val box = AlertDialog.Builder(this).setTitle("${agent.role}")
                .setMessage("Try: \"${agent.example}\"")
                .setPositiveButton("Type it") { _, _ -> fill(agent.example) }
                .setNegativeButton("Close", null)
            val run = agent.command
            if (run.isNotEmpty()) box.setNeutralButton("Run now") { _, _ ->
                if (run == "@camera" || run == "@file") screen(ChatActivity::class.java, run) else command(run)
            }
            box.show()
        }, 8)
    }

    private fun tool(name: String, note: String, click: () -> Unit) = add(row(name, note, ACCENT, click), 8)

    private fun group(name: String) {
        add(text(name, 28f, TEXT, true), 16)
        add(text(when (name) {
            "Daily" -> "Time, plans, memory and people"
            "Learn" -> "Search, study, code and files"
            "Business" -> "Money, markets and content"
            else -> "Health, background work and settings"
        }, 13f, SOFT), 2)
        title("AGENTS")
        GROUPS.getValue(name).forEach { agent(it) }
        if (name == "System") {
            Team.agents(this).forEach { made ->
                add(row(made.optString("name"), "New agent · ${made.optString("job").take(70)}", GOOD) {
                    fill("${made.optString("name")}, ")
                }, 8)
            }
        }
        title("TOOLS")
        when (name) {
            "Daily" -> {
                tool("Tasks and missions", "Run multi step work") { screen(MissionsActivity::class.java) }
                tool("Reminders", "See what is pending") { command("show my reminders") }
                tool("Focus timer", "25 minutes") { command("focus 25") }
                tool("Full chat", "History and attachments") { screen(ChatActivity::class.java) }
            }
            "Learn" -> {
                tool("My library", "Saved documents") { command("my library") }
                tool("Quiz me", "Study cards") { command("quiz me") }
                tool("Knowledge graph", "Companies and people") { screen(GraphActivity::class.java) }
            }
            "Business" -> {
                tool("Financial research", "SEC filings and insiders") { screen(FinanceActivity::class.java) }
                tool("Watchlist", "Stocks and topics you track") { command("my watchlist") }
                tool("Business summary", "Sales and expenses") { command("business summary") }
                tool("Budget", "This month's spending") { command("my budget") }
            }
            else -> {
                tool("Run system check again", "Spin up and test every agent") { tab = "Home"; recheck(); render() }
                tool(if (Autopilot.on(this)) "Autopilot is on" else "Autopilot is off", "Tap to switch") {
                    Autopilot.set(this, !Autopilot.on(this)); render()
                }
                tool("Keys and voice", "Fish Audio and other services") { screen(KeysActivity::class.java) }
                tool("Main settings", "Gemini and Tavily keys, chat options") { screen(ChatActivity::class.java, "@settings") }
                tool("Previous screens", "The older command HUD") { screen(HudActivity::class.java) }
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("tab", tab)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        val filter = IntentFilter(WakeWordService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voice, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(voice, filter)
        Brain.onChange = { if (tab == "Home" && !input.hasFocus()) render() }
        // A fresh check and greeting on opening, and again after ten minutes away
        if (!checking) {
            if (report == null || SystemClock.elapsedRealtime() - bootedAt > 600_000) boot() else render()
        }
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null
        runCatching { unregisterReceiver(voice) }
        super.onPause()
    }

    override fun onDestroy() {
        Providers.stop()
        super.onDestroy()
    }
}
