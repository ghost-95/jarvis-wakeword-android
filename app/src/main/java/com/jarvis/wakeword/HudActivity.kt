package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Eleven screens in one: every number shown is read from the app itself. */
class HudActivity : Activity() {

    companion object {
        var visible = false
        private val TABS = listOf("HOME", "VORTEX", "VOICE", "MISSIONS", "FINANCE", "GRAPH",
            "MEMORY", "SEARCH", "SECURITY", "SETTINGS", "CODE LAB", "SKILLS")
    }

    private var tab = "HOME"
    private val main = Handler(Looper.getMainLooper())
    private lateinit var subtitle: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var hero: HeroView? = null
    private var shown = ""
    private var busy = false
    private val answers = HashMap<String, String>()
    private var ticker = "NVDA"
    private var voiceState = WakeWordService.STATE_STANDBY
    private var voiceText = "Say Hey JARVIS, or tap the microphone."

    private val voice = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(WakeWordService.EXTRA_STATE) ?: return
            val words = intent.getStringExtra(WakeWordService.EXTRA_TEXT).orEmpty()
            hero?.level = intent.getFloatExtra(WakeWordService.EXTRA_LEVEL, 0f)
            val changed = state != voiceState || (words.isNotBlank() && words != voiceText)
            voiceState = state
            if (words.isNotBlank()) voiceText = words
            if (changed && tab == "VOICE") render()
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (signature() != shown) render()
            main.postDelayed(this, 2500)
        }
    }

    private fun dp(value: Int) = HudDesign.dp(this, value)
    private fun text(value: String, size: Float = 13f, color: String = HudDesign.WHITE, bold: Boolean = false) =
        HudDesign.text(this, value, size, color, bold)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Brain.load(this)
        tab = state?.getString("tab") ?: intent.getStringExtra("screen") ?: "HOME"
        window.statusBarColor = HudDesign.color(HudDesign.BACKGROUND)
        window.navigationBarColor = HudDesign.color(HudDesign.BACKGROUND)

        val title = text("J.A.R.V.I.S.", 26f, HudDesign.CYAN, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
            setShadowLayer(18f, 0f, 0f, HudDesign.color(HudDesign.CYAN))
        }
        subtitle = text("", 9f, HudDesign.MUTED).apply { gravity = Gravity.CENTER; letterSpacing = 0.1f }
        tabs = LinearLayout(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), dp(20))
        }
        scroll = ScrollView(this).apply { addView(body) }
        input = EditText(this).apply {
            textSize = 14f
            setSingleLine(true)
            setTextColor(HudDesign.color(HudDesign.WHITE))
            setHintTextColor(HudDesign.color(HudDesign.MUTED))
            background = HudDesign.panel(this@HudActivity, "#0D1927", "#356080", 24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(12))
            addView(round("＋") { command("open my files") })
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
            addView(round("🎙") { talk(WakeWordService.ACTION_TALK) })
            addView(round("➤") { submit() })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(HudDesign.color(HudDesign.BACKGROUND))
            fitsSystemWindows = true
            setPadding(0, dp(8), 0, 0)
            addView(title)
            addView(subtitle)
            addView(HorizontalScrollView(this@HudActivity).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(dp(10), dp(8), dp(10), dp(4))
                addView(tabs)
            })
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar)
        })
        render()
    }

    private fun round(icon: String, click: () -> Unit) = text(icon, 18f, HudDesign.CYAN, true).apply {
        gravity = Gravity.CENTER
        background = HudDesign.panel(this@HudActivity, "#132438", "#50DFFF", 24)
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(3) }
        setOnClickListener { click() }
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
        main.post(refresh)
    }

    override fun onPause() {
        visible = false
        main.removeCallbacks(refresh)
        runCatching { unregisterReceiver(voice) }
        super.onPause()
    }

    private fun open(name: String) {
        tab = name
        render()
        scroll.scrollTo(0, 0)
    }

    private fun screen(type: Class<out Activity>) = startActivity(Intent(this, type))

    private fun talk(action: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        startForegroundService(Intent(this, WakeWordService::class.java).setAction(action))
        if (tab != "VOICE" && action == WakeWordService.ACTION_TALK) open("VOICE")
    }

    /** Sends a command to the brain and shows the answer on the screen it came from. */
    private fun command(words: String, work: () -> String = { Brain.reply(applicationContext, words) }) {
        if (busy) return
        busy = true
        val from = tab
        answers[from] = "Working…"
        render()
        Thread {
            val answer = try { work() } catch (e: Exception) { "Something went wrong: ${e.message}" }
            main.post {
                busy = false
                answers[from] = answer
                if (!isDestroyed) render()
            }
        }.start()
    }

    private fun submit() {
        val words = input.text.toString().trim()
        if (words.isEmpty()) return
        input.setText("")
        when (tab) {
            "MISSIONS" -> { Missions.create(this, words); render() }
            "SEARCH" -> command(if (words.startsWith("search ", true)) words else "search $words")
            "CODE LAB" -> command(words) {
                Brain.think(applicationContext, "Write code for this request, with short notes. You cannot run or test it, so do not say you did.\n$words")
                    .lines().filterNot { it.trim().startsWith("```") }.joinToString("\n")
            }
            else -> command(words)
        }
    }

    private fun active(missions: List<JSONObject>) =
        missions.filter { it.optString("status") in listOf("PENDING", "PLANNING", "RUNNING", "WAITING_FOR_APPROVAL", Missions.ASK) }

    private fun reminders() = JSONArray(Brain.prefs(this).getString("reminders", "[]")).length()

    private fun signature() = "$tab $busy ${Missions.all(this)} ${Autopilot.events(this).lastOrNull()} " +
        "${Autopilot.on(this)} ${Graph.links(this).size} ${Team.pending(this)} ${Team.agents(this).size}"

    // ---------- building blocks ----------

    private fun add(view: View, top: Int = 10) =
        body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })

    private fun hero(kind: HeroKind, nodes: List<HeroNode>, centre: String = "", height: Int = 340) {
        hero = HeroView(this, kind, nodes, centre).also { it.busy = busy }
        body.addView(hero, LinearLayout.LayoutParams(-1, dp(height)))
    }

    private fun node(icon: String, label: String, note: String, color: String, tap: () -> Unit) =
        HeroNode(icon, label, note, color, tap)

    private fun panel(title: String, value: String, accent: String = HudDesign.CYAN, click: (() -> Unit)? = null) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = HudDesign.panel(this@HudActivity, "#0E1C2C", accent, 16)
            setPadding(dp(13), dp(12), dp(13), dp(12))
            addView(text(title, 14f, accent, true))
            addView(text(value, 11f, HudDesign.MUTED).apply { setPadding(0, dp(4), 0, 0) })
            if (click != null) setOnClickListener { click() }
        }

    private fun pair(a: View, b: View) = add(LinearLayout(this).apply {
        addView(a, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(5) })
        addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(5) })
    })

    private fun chips(vararg items: kotlin.Pair<String, () -> Unit>) {
        items.toList().chunked(3).forEach { line ->
            add(HudDesign.row(this, *line.map { HudDesign.action(this, it.first, HudDesign.CYAN, it.second) }.toTypedArray()), 8)
        }
    }

    private fun result() {
        val answer = answers[tab] ?: return
        add(text(answer, 13f).apply {
            background = HudDesign.panel(this@HudActivity, "#0B1826", "#50DFFF", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setTextIsSelectable(true)
            if (tab == "CODE LAB") typeface = Typeface.MONOSPACE
        })
    }

    private fun show(title: String, value: String) =
        AlertDialog.Builder(this).setTitle(title).setMessage(value.ifEmpty { "Nothing yet." })
            .setPositiveButton("Close", null).show()

    private fun audit() = Missions.all(this).takeLast(5).joinToString("\n\n") { task ->
        val log = task.optJSONArray("log") ?: JSONArray()
        task.optString("goal") + "\n" + (0 until log.length()).joinToString("\n") { log.getString(it) }
    } + "\n\n" + Autopilot.events(this).takeLast(15).joinToString("\n")

    private fun pipeline(task: JSONObject?) {
        if (task == null) {
            add(panel("Current mission", "None running. Open Missions and type an objective."))
            return
        }
        val steps = task.getJSONArray("steps")
        val lines = (0 until steps.length()).joinToString("\n") {
            val step = steps.getJSONObject(it)
            val mark = when (step.optString("status")) { "DONE" -> "✓"; "RUNNING" -> "◉"; "FAILED" -> "✕"; else -> "○" }
            "$mark  ${step.optString("agent")}  ·  ${step.optString("task").take(70)}"
        }
        val done = (0 until steps.length()).count { steps.getJSONObject(it).optString("status") == "DONE" }
        add(panel("“${task.optString("goal").take(90)}”",
            "${task.optString("status")}  $done/${steps.length()}\n$lines") { screen(MissionsActivity::class.java) })
    }

    private fun ideas() {
        Team.pending(this).lastOrNull()?.let { idea ->
            val id = idea.optLong("id")
            add(panel("✦ NEW IDEA", Team.describe(idea), HudDesign.PURPLE))
            fun answer(yes: Boolean) { val said = Team.decide(this, id, yes); render(); show("Team", said) }
            chips("Approve" to { answer(true) }, "Reject" to { answer(false) })
        }
    }

    private fun permission() {
        ideas()
        val task = Missions.needingPermission(this) ?: return
        val ticket = Missions.ticket(task)
        val id = task.getLong("id")
        add(panel("⚠ ALLOW THIS TASK?", "${task.optString("goal")}\n\n${Missions.plan(task)}", HudDesign.AMBER))
        chips("Allow" to { Missions.allow(this, id, ticket); render() }, "Deny" to { Missions.deny(this, id); render() })
    }

    private fun approval(missions: List<JSONObject>) {
        val waiting = missions.firstOrNull { it.optString("status") == "WAITING_FOR_APPROVAL" } ?: return
        add(panel("⚠ APPROVAL REQUEST", "${waiting.optString("goal").take(120)}\nTap to read the exact text, then approve or reject.",
            HudDesign.AMBER) { screen(MissionsActivity::class.java) })
    }

    // ---------- screens ----------

    private fun render() {
        shown = signature()
        tabs.removeAllViews()
        TABS.forEach { name ->
            val on = name == tab
            tabs.addView(text(name, 11f, if (on) HudDesign.CYAN else HudDesign.MUTED, true).apply {
                background = HudDesign.panel(this@HudActivity, if (on) "#12344A" else "#0D1927",
                    if (on) "#50DFFF" else "#2A4057", 18)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { open(name) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        val y = scroll.scrollY
        body.removeAllViews()
        hero = null
        val missions = Missions.all(this)
        input.hint = when (tab) {
            "MISSIONS" -> "New objective…"
            "SEARCH" -> "Search the web…"
            "CODE LAB" -> "Describe the code you need…"
            else -> "Ask J.A.R.V.I.S.…"
        }
        when (tab) {
            "HOME" -> home(missions)
            "VORTEX" -> vortexScreen(missions)
            "VOICE" -> voiceScreen()
            "MISSIONS" -> missionScreen(missions)
            "FINANCE" -> financeScreen()
            "GRAPH" -> graphScreen()
            "MEMORY" -> memoryScreen()
            "SEARCH" -> searchScreen()
            "SECURITY" -> securityScreen(missions)
            "SETTINGS" -> settingsScreen()
            "SKILLS" -> skillsScreen()
            else -> codeScreen()
        }
        result()
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun home(missions: List<JSONObject>) {
        subtitle.text = "AUTONOMOUS ORCHESTRATION SYSTEM"
        hero(HeroKind.BRAIN, listOf(
            node("⌕", "RESEARCH", "", HudDesign.CYAN) { open("SEARCH") },
            node("▦", "PLANNING", "", HudDesign.BLUE) { open("MISSIONS") },
            node("‹›", "CODING", "", HudDesign.PURPLE) { open("CODE LAB") },
            node("$", "FINANCE", "", HudDesign.AMBER) { open("FINANCE") },
            node("➚", "EXECUTION", "", HudDesign.GREEN) { open("VORTEX") },
            node("⛨", "SECURITY", "", HudDesign.RED) { open("SECURITY") }
        ))
        permission()
        add(panel("Hello Sir.", if (active(missions).isEmpty()) "Awaiting your directive." else "Working on your missions."), 4)
        pair(panel("${active(missions).size}", "ACTIVE MISSIONS") { open("MISSIONS") },
            panel("${reminders()}", "REMINDERS", HudDesign.BLUE) { command("show my reminders") })
        pair(panel("${Graph.links(this).size}", "GRAPH LINKS", HudDesign.AMBER) { open("GRAPH") },
            panel("${Autopilot.battery(this)}%", "BATTERY · ${Autopilot.freeGb(this)} GB free", HudDesign.GREEN))
        chips("Brief me" to { command("brief me") }, "Locate" to { command("where am i") },
            "Notes" to { command("show my notes") }, "Vortex" to { open("VORTEX") },
            "Filings" to { open("FINANCE") }, "Memory" to { open("MEMORY") })
    }

    private fun vortexScreen(missions: List<JSONObject>) {
        subtitle.text = "THE VORTEX · MULTI-AGENT ORCHESTRATION"
        val running = missions.lastOrNull { it.optString("status") in listOf("PLANNING", "RUNNING") }
        val steps = running?.optJSONArray("steps")
        val agent = (0 until (steps?.length() ?: 0)).map { steps!!.getJSONObject(it) }
            .firstOrNull { it.optString("status") == "RUNNING" }?.optString("agent").orEmpty()
        fun state(name: String) = if (agent == name) "WORKING" else "idle"
        add(text("AUTOPILOT: ${if (Autopilot.on(this)) "ACTIVE" else "OFF"}  •  CYCLES: ${Autopilot.cycles(this)}  •  " +
            "COMPLETED: ${missions.count { it.optString("status") == "COMPLETED" }}", 10f, HudDesign.GREEN, true), 0)
        hero(HeroKind.VORTEX, listOf(
            node("◎", "CORE", if (running == null) "idle" else "active", HudDesign.CYAN) { open("HOME") },
            node("◷", "PLANNING", if (running?.optString("status") == "PLANNING") "WORKING" else state("PLANNING"), HudDesign.BLUE) { open("MISSIONS") },
            node("‹›", "CODING", state("CODING"), HudDesign.PURPLE) { open("CODE LAB") },
            node("$", "FINANCE", state("FINANCE"), HudDesign.AMBER) { open("FINANCE") },
            node("⛨", "SECURITY", "gate on", HudDesign.BLUE) { open("SECURITY") },
            node("⌕", "RESEARCH", state("RESEARCH"), HudDesign.GREEN) { open("SEARCH") }
        ), height = 380)
        hero?.busy = running != null
        permission()
        add(panel("Team (${Team.agents(this).size} new)", Team.agents(this).joinToString("\n") {
            "${it.optString("name")}: ${it.optString("job").take(80)}"
        }.ifEmpty { "No new agents yet." }, HudDesign.PURPLE))
        chips("Find improvements" to { command("find improvements") })
        pipeline(running ?: missions.lastOrNull())
        pair(panel("${active(missions).size}", "ACTIVE TASKS") { open("MISSIONS") },
            panel("${missions.count { it.optString("status") == "WAITING_FOR_APPROVAL" } + Autopilot.proposals(this).size}",
                "APPROVAL QUEUE", HudDesign.AMBER) { screen(VortexActivity::class.java) })
        add(panel("Timeline", Autopilot.events(this).takeLast(5).reversed().joinToString("\n").ifEmpty { "No events yet." }))
        chips("Run mission" to { open("MISSIONS") },
            (if (Autopilot.on(this)) "Stop autopilot" else "Start autopilot") to { Autopilot.set(this, !Autopilot.on(this)); render() },
            "Command view" to { screen(VortexActivity::class.java) },
            "Finance" to { open("FINANCE") }, "Graph" to { open("GRAPH") },
            "Rules" to { show("Approved rules", Autopilot.lessons(this).joinToString("\n\n")) })
    }

    private fun voiceScreen() {
        subtitle.text = "VOICE MODE · ${voiceState.uppercase()}"
        hero(HeroKind.ORB, emptyList(), height = 330)
        hero?.busy = voiceState == WakeWordService.STATE_THINKING || voiceState == WakeWordService.STATE_SPEAKING
        hero?.setOnClickListener { talk(WakeWordService.ACTION_INTERRUPT) }
        add(panel("J.A.R.V.I.S.", voiceText.take(600)), 0)
        val prefs = Brain.prefs(this)
        pair(panel("Voice lock", if (SpeakerId.enabled(this)) "On: only your voice" else "Off", HudDesign.PURPLE),
            panel("Talk-over", if (prefs.getBoolean("talk_over", true)) "On" else "Off", HudDesign.GREEN) { open("SETTINGS") })
        chips("Talk" to { talk(WakeWordService.ACTION_TALK) }, "Interrupt" to { talk(WakeWordService.ACTION_INTERRUPT) },
            "End session" to { talk(WakeWordService.ACTION_STANDBY) }, "Voice log" to { command("voice log") },
            "Text chat" to { finish() })
    }

    private fun missionScreen(missions: List<JSONObject>) {
        subtitle.text = "MISSION CONTROL · ${active(missions).size} ACTIVE · " +
            "${missions.count { it.optString("status") == "COMPLETED" }} COMPLETED"
        val task = active(missions).lastOrNull() ?: missions.lastOrNull()
        hero(HeroKind.HUB, listOf("PLANNING", "RESEARCH", "CODING", "WRITER", "REVIEW").map { name ->
            val steps = task?.optJSONArray("steps")
            val state = (0 until (steps?.length() ?: 0)).map { steps!!.getJSONObject(it) }
                .lastOrNull { it.optString("agent") == name }?.optString("status") ?: "—"
            val color = when (state) { "DONE" -> HudDesign.GREEN; "RUNNING" -> HudDesign.CYAN; "FAILED" -> HudDesign.RED; else -> HudDesign.MUTED }
            node(if (state == "DONE") "✓" else "●", name, state, color) { screen(MissionsActivity::class.java) }
        }, task?.optString("status") ?: "IDLE", 320)
        permission()
        pipeline(task)
        approval(missions)
        chips("Mission board" to { screen(MissionsActivity::class.java) },
            "Pause all" to { active(missions).forEach { Missions.pause(this, it.getLong("id")) }; render() },
            "Audit log" to { show("Audit log", audit()) })
    }

    private fun financeScreen() {
        subtitle.text = "FINANCIAL INTELLIGENCE · SEC EDGAR"
        add(EditText(this).apply {
            setText(ticker)
            hint = "Ticker or company"
            setSingleLine(true)
            setTextColor(HudDesign.color(HudDesign.WHITE))
            setHintTextColor(HudDesign.color(HudDesign.MUTED))
            background = HudDesign.panel(this@HudActivity, "#0D1927", "#356080", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { ticker = s.toString().trim() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }, 0)
        val trades = { command("insider trades $ticker") }
        val filings = { command("filings $ticker") }
        val summary = { command("summarize annual report $ticker") }
        val risks = { command("risks for $ticker") }
        hero(HeroKind.HUB, listOf(
            node("▤", "FILINGS", "10-K 10-Q 8-K", HudDesign.CYAN, filings),
            node("⇄", "INSIDERS", "Form 4", HudDesign.AMBER, trades),
            node("⚠", "RISKS", "yearly figures", HudDesign.RED, risks),
            node("✎", "SUMMARY", "latest report", HudDesign.PURPLE, summary),
            node("⬡", "GRAPH", "links", HudDesign.GREEN) { open("GRAPH") }
        ), ticker.uppercase(), 320)
        pair(panel("Filing analyzer", "Summary of the latest 10-K or 10-Q", HudDesign.CYAN, summary),
            panel("Insider trades", "Reported buys and sales", HudDesign.PURPLE, trades))
        pair(panel("Risk check", "Four basic warning signs", HudDesign.AMBER, risks),
            panel("Indian markets", "No NSE/BSE data source connected yet", HudDesign.MUTED))
        chips("Compare" to {
            val box = EditText(this).apply { hint = "Second company" }
            AlertDialog.Builder(this).setTitle("Compare $ticker with").setView(box)
                .setPositiveButton("Compare") { _, _ -> command("compare companies $ticker and ${box.text}") }
                .setNegativeButton("Cancel", null).show()
        }, "Filings" to filings, "Research desk" to { screen(FinanceActivity::class.java) })
    }

    private fun graphScreen() {
        val links = Graph.links(this)
        val names = links.flatMap { listOf(it.from, it.to) }
        subtitle.text = "KNOWLEDGE GRAPH · ${names.distinct().size} NODES · ${links.size} LINKS"
        // The most connected entry sits in the middle, its busiest neighbours around it
        val count = names.groupingBy { it }.eachCount()
        val centre = count.maxByOrNull { it.value }?.key.orEmpty()
        val near = links.filter { it.from == centre || it.to == centre }
            .map { if (it.from == centre) it.to else it.from }.distinct().takeLast(7)
        fun details(name: String) = show(name, links.filter { it.from == name || it.to == name }
            .joinToString("\n\n") { "${it.from} → ${it.how} → ${it.to}" })
        val colors = listOf(HudDesign.CYAN, HudDesign.AMBER, HudDesign.PURPLE, HudDesign.GREEN, HudDesign.BLUE)
        hero(HeroKind.HUB, near.mapIndexed { i, name ->
            node("●", name.take(14), "", colors[i % colors.size]) { details(name) }
        }, centre.ifEmpty { "EMPTY" }, 400)
        if (links.isEmpty()) add(panel("No links yet", "Run Filings or Insiders on a company first.") { open("FINANCE") })
        else add(panel("Latest links", links.takeLast(5).reversed().joinToString("\n") { "${it.from} → ${it.how} → ${it.to}" }))
        chips("Explore graph" to { screen(GraphActivity::class.java) }, "Trace centre" to { if (centre.isNotEmpty()) details(centre) })
    }

    private fun memoryScreen() {
        val memories = Memory.get(this).all()
        subtitle.text = "PERSISTENT MEMORY BANK · ${memories.size} SAVED"
        hero(HeroKind.SPHERE, emptyList(), height = 290)
        pair(panel("Memories", "${memories.size} things you asked me to remember") {
            show("Memories", memories.joinToString("\n\n") { it.second })
        }, panel("Knowledge graph", "${Graph.links(this).size} links", HudDesign.BLUE) { open("GRAPH") })
        pair(panel("Approved rules", "${Autopilot.lessons(this).size} lessons", HudDesign.AMBER) {
            show("Rules", Autopilot.lessons(this).joinToString("\n\n"))
        }, panel("Chat history", "${Brain.log.size} lines", HudDesign.PURPLE) { finish() })
        chips("Search memory" to {
            val box = EditText(this)
            AlertDialog.Builder(this).setTitle("Search memory").setView(box).setPositiveButton("Search") { _, _ ->
                show("Matches", Memory.get(this).find(box.text.toString()).joinToString("\n\n") { it.second })
            }.setNegativeButton("Cancel", null).show()
        }, "Audit log" to { show("Audit log", audit()) })
    }

    private fun searchScreen() {
        subtitle.text = "UNIVERSAL SEARCH · 5-PHASE DISCOVERY"
        hero(HeroKind.SPHERE, listOf("Intent", "Queries", "Sources", "Verify", "Brief").mapIndexed { i, name ->
            node("${i + 1}", name, if (busy) "working" else "ready", if (i == 3) HudDesign.AMBER else HudDesign.CYAN) {}
        }, height = 340)
        add(panel("How to use", "Type a question below. The answer and its sources appear here. " +
            "Add “verify” to have claims cross-checked."), 0)
        chips("Tech news" to { command("latest news about technology in India") }, "To mission" to { open("MISSIONS") })
    }

    private fun securityScreen(missions: List<JSONObject>) {
        subtitle.text = "SECURITY GATE · RISK AND AUDIT"
        hero(HeroKind.SHIELD, emptyList(), height = 300)
        add(panel("LOW RISK: automatic", "Missions can search the web, think, write and save a new report to Downloads.", HudDesign.GREEN), 0)
        add(panel("HIGH RISK: your approval", "Sharing a mission result. Approval covers only the exact text you saw.", HudDesign.AMBER))
        add(panel("NOT AVAILABLE TO AUTOPILOT", "Deleting your files, sending messages, installing and spending money.", HudDesign.RED))
        approval(missions)
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        add(panel("Keys and permissions", "Microphone: ${if (mic) "allowed" else "off"}\n" +
            "Over other apps: ${if (Settings.canDrawOverlays(this)) "allowed" else "off"}\n" +
            "API keys are kept in the app's private storage. They are not separately encrypted."))
        chips("Audit log" to { show("Audit log", audit()) }, "Background check" to { command("background check") })
    }

    private fun settingsScreen() {
        subtitle.text = "SYSTEM SETTINGS · DIAGNOSTICS"
        val prefs = Brain.prefs(this)
        hero(HeroKind.SPHERE, emptyList(), height = 230)
        fun model(title: String, key: String, fallback: String) {
            val value = prefs.getString(key, fallback).orEmpty()
            add(panel(title, "$value   (tap to change)") {
                val box = EditText(this).apply { setText(value) }
                AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("Save") { _, _ ->
                    prefs.edit().putString(key, box.text.toString().trim()).apply(); render()
                }.setNegativeButton("Cancel", null).show()
            }, 6)
        }
        model("Strong model", "smart_model", "gemini-3.8-flash")
        model("Fast model", "model", "gemini-3.5-flash-lite")
        fun saved(key: String) = if (prefs.getString(key, "").isNullOrBlank()) "missing" else "saved"
        add(panel("API keys", "Gemini: ${saved("gemini")}   Tavily: ${saved("tavily")}\nChange them in chat settings.") { finish() }, 6)
        fun toggle(title: String, on: Boolean, change: (Boolean) -> Unit) =
            add(panel("$title:  ${if (on) "ON" else "OFF"}", "Tap to switch", if (on) HudDesign.GREEN else HudDesign.MUTED) {
                change(!on); render()
            }, 6)
        add(panel("＋ Add API keys", "Voice, coding brain, images, share prices, automation", HudDesign.PURPLE) {
            screen(KeysActivity::class.java)
        })
        toggle("Autopilot", Autopilot.on(this)) { Autopilot.set(this, it) }
        fun flag(title: String, key: String, fallback: Boolean) =
            toggle(title, prefs.getBoolean(key, fallback)) { prefs.edit().putBoolean(key, it).apply() }
        flag("Talk-over interruption", "talk_over", true)
        flag("Listen when app opens", "auto_listen", true)
        flag("Quiet mode", "quiet", false)
        flag("Offline mode", "offline", false)
        flag("Open this HUD at start", "hud_home", true)
        chips("System check" to { command("run diagnostics") }, "Background check" to { command("background check") },
            "Voice log" to { command("voice log") })
    }

    /** Fills the input bar so you only type the missing part. */
    private fun fill(start: String) {
        input.setText(start)
        input.setSelection(start.length)
        input.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, 0)
    }

    private fun skillsScreen() {
        subtitle.text = "SKILLS · 10 NEW ABILITIES"
        add(panel("Tap a card", "Cards ending in … fill the bar below; finish the line and press send."), 0)
        pair(panel("Track a stock…", "New SEC filing alerts") { fill("track stock ") },
            panel("Track a topic…", "New headline alerts", HudDesign.BLUE) { fill("track topic ") })
        pair(panel("Library (${Skills.libraryCount(this)})", "Show saved documents", HudDesign.PURPLE) { command("my library") },
            panel("Ask library…", "Answers from your documents", HudDesign.PURPLE) { fill("ask library ") })
        pair(panel("Study…", "Makes flashcards", HudDesign.GREEN) { fill("study ") },
            panel("Quiz me", "${Skills.cardCount(this)} cards saved", HudDesign.GREEN) { command("quiz me") })
        pair(panel("Focus 25", "Timer with alert", HudDesign.AMBER) { command("focus 25") },
            panel("Budget", "Month's spending", HudDesign.AMBER) { command("my budget") })
        pair(panel("Phone vitals", "Heat, RAM, storage") { command("vitals") },
            panel("Translate…", "Any language", HudDesign.BLUE) { fill("translate to hindi: ") })
        pair(panel("Self-test", "What works, what fails", HudDesign.RED) { command("self test") },
            panel("Review my day", "Missions, focus, money", HudDesign.GREEN) { command("review my day") })
        chips("Show answer" to { command("show answer") }, "Got it" to { command("got it") },
            "Missed it" to { command("missed it") }, "Watchlist" to { command("my watchlist") },
            "Check now" to { command("check watchlist") }, "Stop focus" to { command("stop focus") })
    }

    private fun codeScreen() {
        subtitle.text = "CODING AGENT · CODE LAB"
        hero(HeroKind.HELIX, emptyList(), height = 290)
        add(panel("Coding agent", "Describe what you need below. It writes code; it cannot build or test it on the phone. " +
            "GitHub Actions does the building."), 0)
        chips("Copy" to {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("code", answers["CODE LAB"].orEmpty()))
        }, "Save" to {
            val code = answers["CODE LAB"]
            if (code != null && !busy) {
                val ok = Extras.download(this, "jarvis-code-${System.currentTimeMillis()}.txt", "text/plain") { it.write(code.toByteArray()) }
                show("Save", if (ok) "Saved in Downloads." else "Could not save.")
            }
        })
    }
}
