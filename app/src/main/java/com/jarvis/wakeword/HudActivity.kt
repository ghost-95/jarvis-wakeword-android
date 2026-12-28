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
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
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
import android.widget.PopupMenu
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/** The one JARVIS interface. Chat is opened from here when you want to type at length. */
class HudActivity : Activity() {

    companion object {
        var visible = false
        /** Five tabs. Every screen sits under one of them. */
        private val GROUPS = linkedMapOf(
            "HOME" to listOf("HOME"),
            "CHAT" to listOf("CHAT", "VOICE", "SEARCH"),
            "TASKS" to listOf("MISSIONS", "VORTEX", "FINANCE", "GRAPH", "CODE LAB"),
            "MEDIA" to listOf("SPORTS", "MUSIC", "OTT"),
            "SETTINGS" to listOf("SETTINGS", "SECURITY", "MEMORY", "SKILLS"))
        private val TABS = GROUPS.values.flatten()
        private val NAMES = mapOf("VOICE" to "VOICE", "CHAT" to "CHAT", "VORTEX" to "AUTOPILOT", "MISSIONS" to "MISSIONS", "FINANCE" to "FINANCE",
            "GRAPH" to "GRAPH", "SECURITY" to "SECURITY")
        private val quotes = LinkedHashMap<String, String>()
        private var quotesAt = 0L
        private var report: Startup.Report? = null
        private var greeting = ""
        private var bootedAt = 0L
        private var sport = "Cricket"
        private var series = false
        private var genre = ""
        private val matches = HashMap<String, kotlin.Pair<Long, List<Feeds.Match>>>()
        private val shows = HashMap<String, kotlin.Pair<Long, List<Feeds.Show>>>()
    }

    private lateinit var root: FrameLayout
    private var checking = false
    private var loading = ""
    private var feedError = ""
    private var feedFailed = ""

    private fun chat(action: String? = null) =
        startActivity(Intent(this, ChatActivity::class.java).apply { if (action != null) putExtra("action", action) })

    private var tab = "HOME"
    private val main = Handler(Looper.getMainLooper())
    private lateinit var title: TextView
    private lateinit var rightButton: FrameLayout
    private lateinit var subtitle: TextView
    private lateinit var tabs: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var hero: ArtView? = null
    private var wave: WaveView? = null
    private var picked = ""
    private var filter = ""
    private var answerView: View? = null
    private var shown = ""
    private var busy = false
    private val answers = HashMap<String, String>()
    private var ticker = "NVDA"
    private var voiceState = WakeWordService.STATE_STANDBY
    private var voiceText = "Say Hey JARVIS, or tap the microphone."
    private var pendingAttachment: Attachment? = null
    private lateinit var attachmentLabel: TextView
    private val attachmentRequestCode = 31

    private val voice = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(WakeWordService.EXTRA_STATE) ?: return
            val words = intent.getStringExtra(WakeWordService.EXTRA_TEXT).orEmpty()
            val level = intent.getFloatExtra(WakeWordService.EXTRA_LEVEL, 0f)
            hero?.level = level
            wave?.level = level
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
        // A fresh system check and greeting on opening, and again after ten minutes away
        if (!checking && (report == null || SystemClock.elapsedRealtime() - bootedAt > 600_000)) boot()
    }

    override fun onPause() {
        visible = false
        main.removeCallbacks(refresh)
        runCatching { unregisterReceiver(voice) }
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("screen")?.let { open(it) }
    }

    override fun onDestroy() {
        Providers.stop()
        super.onDestroy()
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
        if (WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
        Providers.stop()
        val from = tab
        answers[from] = "Working…"
        render()
        Thread {
            val answer = try { work() } catch (e: Exception) { "Something went wrong: ${e.message}" }
            main.post {
                busy = false
                answers[from] = answer
                if (!isDestroyed) {
                    render()
                    speak(answer)
                    if (tab == from) scroll.post { answerView?.let { scroll.smoothScrollTo(0, it.top) } }
                }
            }
        }.start()
    }

    private fun submit() {
        val words = input.text.toString().trim()
        val file = pendingAttachment
        if (words.isEmpty() && file == null) return
        input.setText("")
        pendingAttachment = null
        if (::attachmentLabel.isInitialized) {
            attachmentLabel.text = ""
            attachmentLabel.visibility = View.GONE
        }
        if (file != null) {
            val prompt = words.ifEmpty { "Describe and analyse the attached file." }
            command(prompt) {
                Brain.reply(applicationContext, prompt, file)
            }
            return
        }
        when (tab) {
            "MISSIONS" -> { Missions.create(this, words); render() }
            "MUSIC" -> command(if (words.startsWith("play ", true)) words else "play $words")
            "SEARCH" -> command(if (words.startsWith("search ", true)) words else "search $words")
            "CODE LAB" -> command(words) {
                Brain.think(applicationContext, "Write code for this request, with short notes. You cannot run or test it, so do not say you did.\\n$words")
                    .lines().filterNot { it.trim().startsWith("```") }.joinToString("\\n")
            }
            else -> command(words)
        }
    }

    private fun chooseHudAttachment() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try {
            startActivityForResult(pick, attachmentRequestCode)
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                this, "Could not open the file picker.", android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != attachmentRequestCode || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            data.flags.let {
                val permission = it and Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (permission != 0) {
                    runCatching { contentResolver.takePersistableUriPermission(uri, permission) }
                }
            }
        } catch (_: Exception) {}

        attachmentLabel.text = "Preparing attachment…"
        attachmentLabel.visibility = View.VISIBLE
        Thread {
            val result = runCatching { readHudAttachment(uri) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { file ->
                    pendingAttachment = file
                    attachmentLabel.text = "📎 ${file.name}  ·  tap to remove"
                    attachmentLabel.visibility = View.VISIBLE
                }.onFailure { error ->
                    pendingAttachment = null
                    attachmentLabel.text = ""
                    attachmentLabel.visibility = View.GONE
                    android.widget.Toast.makeText(
                        this, "Attachment failed: ${error.message ?: "Unable to read file"}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun readHudAttachment(uri: Uri): Attachment {
        var name = "file"
        contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
        }

        val mime = contentResolver.getType(uri) ?: "application/octet-stream"
        val stored = JarvisFileVault.stage(applicationContext, uri, name)
        val staged = stored.file

        if (JarvisFileVault.isText(mime, name)) {
            val preview = JarvisFileVault.textPreview(staged)
            val note = if (stored.size > preview.toByteArray(Charsets.UTF_8).size) {
                "\\n\\n[Preview only. The complete original is stored locally. AI context limits may prevent analysing the entire file.]"
            } else ""
            return Attachment(name, mime, null, preview + note, staged.absolutePath, stored.size)
        }

        if ((mime.startsWith("image/") || mime == "application/pdf") &&
            stored.size <= 4L * 1024L * 1024L) {
            val payload = Base64.encodeToString(staged.readBytes(), Base64.NO_WRAP)
            return Attachment(name, mime, payload, null, staged.absolutePath, stored.size)
        }

        if (listOf("video/", "audio/", "image/").any { mime.startsWith(it) } ||
            mime == "application/pdf") {
            return Attachment(name, mime, null, null, staged.absolutePath, stored.size)
        }

        val detail = "The complete file is stored in JARVIS File Vault. " +
            "Name: $name. Type: $mime. Size: ${stored.size} bytes. " +
            "SHA-256: ${stored.sha256}. The current AI upload integration cannot analyse this large type of file."
        return Attachment(name, mime, null, detail, null, stored.size)
    }

    private fun active(missions: List<JSONObject>) =
        missions.filter { it.optString("status") in listOf("PENDING", "PLANNING", "RUNNING", "WAITING_FOR_APPROVAL", Missions.ASK) }

    private fun reminders() = JSONArray(Brain.prefs(this).getString("reminders", "[]")).length()

    private fun signature() = "$tab $busy ${Missions.all(this)} ${Autopilot.events(this).lastOrNull()} " +
        "${Autopilot.on(this)} ${Brain.log.size} ${Graph.links(this).size} ${Team.pending(this)} ${Team.agents(this).size}"


    // ---------- sizes and text, measured on the design images ----------

    private val k by lazy { resources.displayMetrics.widthPixels / DESIGN_WIDTH }
    private fun u(v: Number) = (v.toFloat() * k).toInt()

    // Keep content margins usable on narrow phones and large displays.
    private fun responsiveSide(v: Number): Int =
        minOf(u(v), HudDesign.dp(this, 24))

    private fun text(value: String, size: Float = 13f, color: String = HudDesign.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k)
            setTextColor(argb(color))
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
            setLineSpacing(3 * k, 1f)
        }

    private fun shape(fill: String, border: String, radius: Number = 10, width: Float = 1.3f) =
        GradientDrawable().apply {
            setColor(argb(fill))
            cornerRadius = radius.toFloat() * k
            setStroke(maxOf(1, (width * k).toInt()), argb(border))
        }

    private fun glowing(fill: String, accent: String, radius: Number = 12) = LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(argb(accent, 45)); cornerRadius = (radius.toFloat() + 3) * k },
        shape(fill, accent, radius)
    )).apply { setLayerInset(1, u(3), u(3), u(3), u(3)) }

    private fun row(vararg views: View, gap: Int = 10) = LinearLayout(this).apply {
        views.forEachIndexed { i, view ->
            addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = u(gap) })
        }
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun icon(name: String, color: String, size: Number) =
        IconView(this, name, color, 0.9f).apply { layoutParams = LinearLayout.LayoutParams(u(size), u(size)) }

    private fun add(view: View, top: Number = 10, side: Number = 18, height: Int = -2) =
        body.addView(view, LinearLayout.LayoutParams(-1, height).apply {
            topMargin = u(top)
            marginStart = responsiveSide(side)
            marginEnd = responsiveSide(side)
        })

    private fun art(view: ArtView, top: Number = 0) {
        hero = view.also { it.busy = busy }
        add(view, top, 0)
    }

    private fun card(title: String, value: String, mark: String = "", accent: String = HudDesign.CYAN,
                     fill: String = "#0E1D2C", border: String = "#27445A", click: (() -> Unit)? = null) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(fill, border)
            setPadding(u(13), u(12), u(13), u(13))
            val head = text(title, 14.5f, HudDesign.WHITE, true)
            if (mark.isEmpty()) addView(head) else addView(LinearLayout(this@HudActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(icon(mark, accent, 24))
                addView(head, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(9) })
            })
            addView(text(value, 11.8f, "#9DB2C4").apply { setPadding(0, u(7), 0, 0) })
            if (click != null) setOnClickListener { click() }
        }

    private fun pill(title: String, mark: String, color: String, click: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = shape("#101F30", "#2C4A62", 9)
        setPadding(u(12), u(13), u(8), u(13))
        addView(icon(mark, color, 22))
        addView(text(title, 13.5f), LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(10) })
        setOnClickListener { click() }
    }

    /** The bracketed buttons along the bottom of the design screens. They scroll sideways. */
    private fun chips(vararg items: kotlin.Pair<String, () -> Unit>, bracket: Boolean = true, top: Number = 12) {
        val line = LinearLayout(this).apply { setPadding(u(18), 0, u(18), 0) }
        items.forEach { (name, click) ->
            val warn = name.startsWith("End") || name.startsWith("Reject") || name.startsWith("Deny") || name.startsWith("Stop")
            line.addView(text(if (bracket) "[ ${name.uppercase()} ]" else name.uppercase(), 12f,
                if (warn) HudDesign.RED else "#C9DCEC").apply {
                background = shape(if (warn) "#2A1420" else "#101F30", if (warn) "#8A3346" else "#2C4A62", 6)
                setPadding(u(11), u(10), u(11), u(10))
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = u(9) })
        }
        add(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) }, top, 0)
    }

    private fun result() {
        val answer = answers[tab] ?: return
        if (tab == "CODE LAB" || tab == "CHAT") return
        val view = text(answer, 13.5f).apply {
            background = shape("#0B1928", "#3C86A8", 12)
            setPadding(u(15), u(14), u(15), u(14))
            setTextIsSelectable(true)
        }
        answerView = view
        add(view, 12)
    }

    private fun field(start: String, hintText: String) = EditText(this).apply {
        setText(start)
        hint = hintText
        setSingleLine(true)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 16 * k)
        setTextColor(argb(HudDesign.WHITE))
        setHintTextColor(argb("#7690A6"))
        background = null
        setPadding(0, 0, 0, 0)
    }

    // ---------- header, tabs and input bar ----------

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Brain.load(this)
        tab = state?.getString("tab") ?: intent.getStringExtra("screen") ?: "HOME"
        // Draw edge-to-edge; the root view applies safe system-bar insets.
        window.statusBarColor = 0x00000000
        window.navigationBarColor = 0x00000000
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        title = text("J.A.R.V.I.S.", 33f, "#8FE9FF").apply {
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.orbitron)
            letterSpacing = 0.06f
            setShadowLayer(14 * k, 0f, 0f, argb("#2FCBFF"))
            setSingleLine(true)
        }
        subtitle = text("", 11.5f, "#8FA6BA").apply { gravity = Gravity.CENTER; setSingleLine(true) }
        rightButton = FrameLayout(this)
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(16), u(14), u(16), u(10))
            setBackgroundColor(argb("#0A1420"))
            addView(IconView(context, "menu", "#CFE4F5", 0.6f).apply { setOnClickListener { menu(this) } },
                LinearLayout.LayoutParams(u(42), u(42)))
            addView(column(title, subtitle.apply { setPadding(0, u(4), 0, 0) }), LinearLayout.LayoutParams(0, -2, 1f))
            addView(rightButton, LinearLayout.LayoutParams(u(44), u(44)))
        }
        tabs = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(11), u(8), u(11), u(2))
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, u(18))
        }
        scroll = ScrollView(this).apply { addView(body); isVerticalScrollBarEnabled = false }
        input = field("", "").apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 14 * k)
            background = shape("#152537", "#34536B", 26)
            setPadding(u(18), u(14), u(14), u(14))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> submit(); true }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape("#0E1C2C", "#2B465C", 14)
            setPadding(u(12), u(9), u(8), u(9))
            addView(IconView(context, "plus", "#6FE0FF", 0.5f, "#12304A", "#3E7C9C").apply {
                setOnClickListener { chooseHudAttachment() }
            }, LinearLayout.LayoutParams(u(43), u(43)))
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(12); marginEnd = u(8) })
            addView(IconView(context, "mic", "#8FEBFF", 0.42f, "#1D7FA8", "#8FEBFF", glow = true).apply {
                setOnClickListener { talk(WakeWordService.ACTION_TALK) }
            }, LinearLayout.LayoutParams(u(62), u(62)))
            addView(IconView(context, "send", "#9FB8CC", 0.46f, "#1A2A3D").apply {
                setOnClickListener { submit() }
            }, LinearLayout.LayoutParams(u(43), u(43)).apply { marginStart = u(5) })
        }
        attachmentLabel = text("", 12f, "#8FE9FF").apply {
            visibility = View.GONE
            setPadding(u(14), u(7), u(14), u(7))
            setOnClickListener {
                pendingAttachment = null
                text = ""
                visibility = View.GONE
            }
        }
        val screenView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(argb("#0A1421"), argb("#070E19"), argb("#060C16")))
            fitsSystemWindows = false
            clipChildren = false
            clipToPadding = false
            addView(header)
            addView(View(context).apply { setBackgroundColor(argb("#1C3346")) }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(tabs)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(attachmentLabel)
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(12), u(6), u(12), u(8)) })
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(argb("#070E18"))
            clipChildren = false
            clipToPadding = false
            addView(screenView, FrameLayout.LayoutParams(-1, -1))

            // Respect camera cutouts, status bar and navigation/gesture area.
            setOnApplyWindowInsetsListener { view, insets ->
                val left = insets.systemWindowInsetLeft
                val top = insets.systemWindowInsetTop
                val right = insets.systemWindowInsetRight
                val bottom = insets.systemWindowInsetBottom
                view.setPadding(left, top, right, bottom)
                insets
            }
        }
        setContentView(root)
        root.requestApplyInsets()
        render()
    }

    private fun menu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        TABS.forEach { popup.menu.add(NAMES[it] ?: it) }
        popup.menu.add("TEXT CHAT")
        popup.setOnMenuItemClickListener { item ->
            val name = item.title.toString()
            if (name == "TEXT CHAT") chat() else open(TABS.firstOrNull { (NAMES[it] ?: it) == name } ?: "HOME")
            true
        }
        popup.show()
    }

    private fun drawTabs(missions: List<JSONObject>) {
        tabs.removeAllViews()
        val group = GROUPS.entries.first { tab in it.value }
        val main = LinearLayout(this)
        GROUPS.forEach { (name, pages) ->
            val on = name == group.key
            main.addView(text(name, 11.5f, if (on) "#8FE9FF" else "#9AB0C4", on).apply {
                gravity = Gravity.CENTER
                setSingleLine(true)
                background = if (on) shape("#12354A", "#4FD8FF", 18, 1.8f) else shape("#0F1E2E", "#263E53", 18)
                setPadding(u(2), u(11), u(2), u(11))
                setOnClickListener { open(pages.first()) }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(3); marginEnd = u(3) })
        }
        tabs.addView(main, LinearLayout.LayoutParams(-1, -2))
        if (group.value.size < 2) return
        val inner = LinearLayout(this)
        group.value.forEach { name ->
            val on = name == tab
            val chip = text(NAMES[name] ?: name, 11.5f, if (on) "#04131C" else "#9AB0C4", on).apply {
                background = if (on) shape("#63DCFF", "#A8EEFF", 14) else shape("#0F1E2E", "#263E53", 14)
                setPadding(u(13), u(7), u(13), u(7))
                setOnClickListener { open(name) }
            }
            inner.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = u(8) })
        }
        tabs.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(u(3), u(8), u(3), 0)
            addView(inner)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun corner() {
        val (name, click) = when (tab) {
            "VORTEX" -> "toggle" to { Autopilot.set(this, !Autopilot.on(this)); render() }
            "SETTINGS" -> "close" to { open("HOME") }
            "SECURITY" -> "lock" to { open("SETTINGS") }
            "CODE LAB" -> "code" to { fill("write a function that ") }
            else -> "sliders" to { open("SETTINGS") }
        }
        rightButton.removeAllViews()
        rightButton.addView(IconView(this, name, "#9FE8FF", 0.55f, "#10283C", "#35708F", if (tab == "HOME") 0.5f else 0.22f).apply {
            setOnClickListener { click() }
        }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun render() {
        shown = signature()
        val y = scroll.scrollY
        body.removeAllViews()
        hero = null
        wave = null
        answerView = null
        val missions = Missions.all(this)
        title.text = if (tab == "VORTEX") "THE VORTEX" else "J.A.R.V.I.S."
        input.hint = when (tab) {
            "MISSIONS" -> "Assign new mission or objective…"
            "SEARCH" -> "Refine search or ask a query…"
            "GRAPH" -> "Search entity or trace relationship…"
            "SETTINGS" -> "Configure system or ask diagnostics…"
            "SECURITY" -> "Review security policy or audit log…"
            "CODE LAB" -> "Refine code or add a function…"
            "SPORTS" -> "Ask about a team or match…"
            "CHAT" -> "Type a message…"
            "MUSIC" -> "Type a song or artist to play…"
            "OTT" -> "Ask what to watch…"
            "VOICE" -> "Speak now… J.A.R.V.I.S. is listening"
            else -> "Ask J.A.R.V.I.S.… (or say \"Hey JARVIS\")"
        }
        corner()
        drawTabs(missions)
        when (tab) {
            "HOME" -> home(missions)
            "SPORTS" -> sportsScreen()
            "MUSIC" -> musicScreen()
            "OTT" -> ottScreen()
            "VORTEX" -> vortexScreen(missions)
            "CHAT" -> chatScreen()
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
        if (tab != "CHAT") scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------- shared cards ----------

    private fun ideas() {
        Team.pending(this).lastOrNull()?.let { idea ->
            val id = idea.optLong("id")
            add(card("NEW IDEA", Team.describe(idea), "spark", HudDesign.PURPLE, "#17142C", "#7E5CC0"))
            fun answer(yes: Boolean) { val said = Team.decide(this, id, yes); render(); show("Team", said) }
            chips("Approve" to { answer(true) }, "Reject" to { answer(false) }, top = 8)
        }
    }

    private fun alertCard(head: String, words: String, detail: String, buttons: List<Triple<String, String, () -> Unit>>) {
        val box = column(
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(icon("warn", HudDesign.AMBER, 20))
                addView(text(head, 14f, HudDesign.AMBER, true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(8) })
            },
            text(words, 12.5f, "#D5E2EE").apply { setPadding(0, u(9), 0, 0) }
        )
        if (detail.isNotEmpty()) box.addView(text(detail, 11.5f, "#9DB2C4").apply { setPadding(0, u(8), 0, 0) })
        box.addView(row(*buttons.map { (name, color, click) ->
            text("[ $name ]", 12.5f, if (color == HudDesign.CYAN) "#04131C" else color, true).apply {
                gravity = Gravity.CENTER
                background = if (color == HudDesign.CYAN) shape("#63DCFF", "#A8EEFF", 7) else shape("#2A1620", color, 7)
                setPadding(u(4), u(11), u(4), u(11))
                setOnClickListener { click() }
            }
        }.toTypedArray()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(13) })
        box.background = glowing("#21170F", "#E59A2F")
        box.setPadding(u(17), u(16), u(17), u(16))
        add(box, 12)
    }

    private fun permission() {
        ideas()
        val task = Missions.needingPermission(this) ?: return
        val ticket = Missions.ticket(task)
        val id = task.getLong("id")
        alertCard("PERMISSION REQUIRED • MISSION #${id % 10000}", task.optString("goal"), Missions.plan(task), listOf(
            Triple("ALLOW", HudDesign.CYAN) { Missions.allow(this, id, ticket); render() },
            Triple("DENY", HudDesign.RED) { Missions.deny(this, id); render() }
        ))
    }

    private fun approval(missions: List<JSONObject>): Boolean {
        val waiting = missions.firstOrNull { it.optString("status") == "WAITING_FOR_APPROVAL" } ?: return false
        alertCard("APPROVAL REQUEST • MISSION #${waiting.getLong("id") % 10000}", waiting.optString("goal").take(140),
            "Read the exact text before you approve it.", listOf(
                Triple("REVIEW & APPROVE", HudDesign.CYAN) { screen(MissionsActivity::class.java) }
            ))
        return true
    }

    private fun steps(task: JSONObject?): List<JSONObject> {
        val list = task?.optJSONArray("steps") ?: return emptyList()
        return (0 until list.length()).map { list.getJSONObject(it) }
    }

    // ---------- screens ----------

    private fun home(missions: List<JSONObject>) {
        subtitle.text = "AUTONOMOUS ORCHESTRATION SYSTEM • V3.9"
        val prefs = Brain.prefs(this)
        val linked = !prefs.getString("tavily", "").isNullOrBlank()
        val links = Graph.links(this).size
        val planning = missions.any { it.optString("status") in listOf("PLANNING", "RUNNING") }
        fun name(x: Float, y: Float, words: String) = ArtLabel(x, y, words, size = 12.5f)
        art(ArtView(this, R.drawable.hud_brain, 86f, 252f, 671f, 772f, listOf(
            name(197f, 392f, "RESEARCH"), name(558f, 392f, "PLANNING"), name(141f, 546f, "SECURITY"),
            name(614f, 546f, "CODING"), name(197f, 693f, "EXECUTION"), name(558f, 693f, "FINANCE"),
            ArtLabel(283f, 386f, "CORE STATUS:\n${voiceState.uppercase()}", size = 10.5f, align = -1),
            ArtLabel(466f, 449f, "PLANNING AGENT", size = 10.5f, align = -1),
            ArtLabel(466f, 462f, if (planning) "[ ACTIVE ]" else "[ IDLE ]", HudDesign.CYAN, 10.5f, -1, true),
            ArtLabel(285f, 589f, "TAVILY RESEARCH FEED", size = 10.5f, align = 1),
            ArtLabel(285f, 602f, if (linked) "[ LINKED ]" else "[ NO KEY ]", if (linked) HudDesign.CYAN else HudDesign.AMBER, 10.5f, 1, true),
            ArtLabel(510f, 606f, "SEC KNOWLEDGE GRAPH", size = 10.5f, align = -1),
            ArtLabel(510f, 619f, "[ $links LINKS ]", HudDesign.GREEN, 10.5f, -1, true)
        ), listOf(
            ArtSpot(197f, 370f, 34f) { open("SEARCH") }, ArtSpot(558f, 370f, 34f) { open("MISSIONS") },
            ArtSpot(141f, 513f, 34f) { open("SECURITY") }, ArtSpot(614f, 513f, 34f) { open("CODE LAB") },
            ArtSpot(197f, 660f, 34f) { open("VORTEX") }, ArtSpot(558f, 660f, 34f) { open("FINANCE") },
            ArtSpot(378f, 505f, 100f) { talk(WakeWordService.ACTION_TALK) }
        ), 378f, 513f, 168f))
        permission()

        val running = active(missions)
        val all = running.flatMap { steps(it) }
        val done = if (all.isEmpty()) 0 else all.count { it.optString("status") == "DONE" } * 100 / all.size
        fun tile(mark: String, value: String, name: String, color: String, fill: String, edge: String,
                 extra: View?, click: () -> Unit) = column(
            icon(mark, color, 22),
            text(value, 20f, color, true).apply { setPadding(0, u(12), 0, u(4)); setSingleLine(true) },
            text(name, 9.5f, "#9DB2C4").apply { setSingleLine(true) }
        ).apply {
            if (extra != null) addView(extra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(9) })
            background = shape(fill, edge)
            setPadding(u(11), u(11), u(9), u(12))
            setOnClickListener { click() }
        }
        val progress = FrameLayout(this).apply {
            minimumHeight = u(6)
            addView(View(context).apply { background = shape("#1D3346", "#1D3346", 3) }, FrameLayout.LayoutParams(-1, u(6)))
            addView(View(context).apply { background = shape("#55DDFF", "#55DDFF", 3) },
                FrameLayout.LayoutParams(u(96 * done / 100), u(6)))
        }
        val battery = Autopilot.battery(this)
        val greet = column(
            text(greeting.ifEmpty { "Checking your systems…" }, 16f, HudDesign.WHITE, true),
            text(report?.let { r -> if (r.problems.isEmpty()) "All agents checked: everything is working."
                    else "${r.problems.size} to look at. Tap to see." } ?: "System check running.", 13f,
                if (report?.problems?.isEmpty() == false) HudDesign.AMBER else "#9DB2C4")
                .apply {
                    setPadding(0, u(8), 0, u(13))
                    setOnClickListener {
                        show("System check", report?.let { r ->
                            (r.system + r.agents).joinToString("\n") { "${it.name}: ${it.note}" }
                        }.orEmpty())
                    }
                },
            row(
                tile("target", "%02d".format(running.size), "ACTIVE MISSIONS", "#55DDFF", "#10283A", "#2E6A88", progress) { open("MISSIONS") },
                tile("clock", "${reminders()}", "REMINDERS", HudDesign.WHITE, "#14212F", "#33485B", null) { command("show my reminders") },
                tile("trend", "${Skills.watched(this).size}", "WATCHLIST", HudDesign.AMBER, "#241F18", "#8A672B", null) { command("my watchlist") },
                tile("bolt", "$battery%", "SYSTEM BATTERY", HudDesign.GREEN, "#10292A", "#2B7A68",
                    text(if (battery > 20) "Status optimal" else "Charge soon", 9.5f, HudDesign.GREEN)) { command("vitals") }
            )
        ).apply {
            background = glowing("#101C2A", "#5C7891", 14)
            setPadding(u(20), u(20), u(20), u(20))
        }
        add(greet, 4, 14)
        add(row(pill("Brief Me", "chat", "#6FD6FF") { command("brief me") },
            pill("Locate", "pin", "#6FB8FF") { command("where am i") },
            pill("Notes", "note", HudDesign.AMBER) { command("show my notes") }), 14, 14)
        add(row(pill("Vortex Center", "swirl", "#6FD6FF") { open("VORTEX") },
            pill("Filings", "doc", HudDesign.AMBER) { open("FINANCE") },
            pill("Memory Bank", "brain", "#9FB0FF") { open("MEMORY") }), 9, 14)
        val events = Startup.today(this)
        add(card("Today", events.joinToString("\n").ifEmpty { "Nothing else scheduled today." }, "calendar"), 10)
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val idea: kotlin.Pair<String, () -> Unit> = when {
            !Autopilot.on(this) -> "I can work in the background and suggest improvements." to
                { Autopilot.set(this, true); render() }
            hour in 5..11 -> "Shall I give you the morning briefing?" to { command("brief me") }
            hour >= 18 -> "Shall I review what got done today?" to { command("review my day") }
            else -> "Want a look at what is worth watching tonight?" to { open("OTT") }
        }
        add(card("Idea for you", idea.first + "\nTap to say yes.", "spark", HudDesign.PURPLE, click = idea.second), 9)
        add(row(pill("Sports", "trend", "#4FE3A8") { open("SPORTS") },
            pill("Music", "speaker", "#B58AFF") { open("MUSIC") },
            pill("OTT", "spark", HudDesign.AMBER) { open("OTT") }), 10, 14)
        chips("Check again" to { boot() }, "All skills" to { open("SKILLS") },
            "Find improvements" to { command("find improvements") }, "Text chat" to { chat() })
    }

    // ---------- startup ----------

    private fun speak(words: String, done: () -> Unit = {}) {
        // While a voice conversation is running, the voice service does the talking
        if (WakeWordService.conversing) return done()
        val clean = words.substringBefore('\u0002').substringBefore("\n\nSource").take(900)
        Providers.speak(this, clean, { done() }, { done() })
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        standby()
    }

    /** Wait for "Hey JARVIS" once the greeting is over. */
    private fun standby() {
        if (visible && Brain.prefs(this).getBoolean("auto_listen", true) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) talk(WakeWordService.ACTION_STANDBY)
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

    /** Checks the system in the background, then greets you. No opening screen. */
    private fun boot() {
        checking = true
        Thread {
            val result = Startup.run(applicationContext)
            val words = Startup.greeting(applicationContext, result)
            main.post {
                checking = false
                if (isDestroyed) return@post
                report = result
                greeting = words
                bootedAt = SystemClock.elapsedRealtime()
                render()
                speak(words) { standby() }
                askPermissions()
            }
        }.start()
    }

    // ---------- sports, music and OTT ----------

    private fun <T> feed(key: String, cache: HashMap<String, kotlin.Pair<Long, List<T>>>, age: Long, work: () -> List<T>): List<T>? {
        val saved = cache[key]
        if (saved != null && System.currentTimeMillis() - saved.first < age) return saved.second
        if (feedFailed != key && loading != key) {
            loading = key
            Thread {
                val result = runCatching(work)
                main.post {
                    loading = ""
                    result.onSuccess { cache[key] = System.currentTimeMillis() to it }
                    result.onFailure { feedFailed = key; feedError = it.message.orEmpty() }
                    if (!isDestroyed) render()
                }
            }.start()
        }
        return saved?.second
    }

    private fun web(address: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(address))) }
            .onFailure { show("Cannot open", "No app can open this link.") }
    }

    private fun waiting(key: String) {
        add(if (feedFailed == key) card("Could not load", feedError.ifEmpty { "Check your internet connection." } +
            "\nTap to try again.", "warn", HudDesign.AMBER) { feedFailed = ""; render() }
        else card("Loading…", "Fetching the latest list.", "clock"), 10)
    }

    private fun sportsScreen() {
        subtitle.text = "SPORTS CENTRE • SCORES FROM ESPN"
        chips(*Feeds.SPORTS.keys.map { name ->
            (if (name == sport) "■ $name" else name) to { sport = name; feedFailed = ""; render() }
        }.toTypedArray(), bracket = false, top = 4)
        val chosen = sport
        val list = feed(chosen, matches, 60_000L) { Feeds.matches(chosen) }
        if (list == null) { waiting(chosen); return }
        if (list.isEmpty()) add(card("No matches", "Nothing listed for $chosen right now.", "clock"), 10)
        list.forEach { game ->
            val live = game.state.startsWith("LIVE")
            add(card(game.title, listOf(game.score, game.state, game.league.takeIf { it != chosen }.orEmpty())
                .filter { it.isNotBlank() }.joinToString("\n"), if (live) "bolt" else "trend",
                if (live) HudDesign.GREEN else HudDesign.CYAN, border = if (live) "#2B7A5A" else "#27445A") {
                command("search ${game.title} ${game.league} match")
            }, 9)
        }
        chips("Refresh" to { matches.remove(chosen); feedFailed = ""; render() },
            "Sports news" to { command("latest $chosen news today") })
    }

    private fun musicScreen() {
        subtitle.text = "MUSIC DECK • PLAYS FROM YOUTUBE"
        val query = field("", "Song, artist or mood…").apply {
            background = shape("#152537", "#34536B", 10)
            setPadding(u(15), u(14), u(15), u(14))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { view, _, _ ->
                if (view.text.isNotBlank()) command("play ${view.text}")
                true
            }
        }
        add(query, 6)
        fun key(code: Int) {
            val audio = getSystemService(android.media.AudioManager::class.java)
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        add(row(pill("Back", "send", "#6FD6FF") { key(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
            pill("Pause", "speaker", "#6FE6C4") { key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
            pill("Next", "send", "#6FD6FF") { key(android.view.KeyEvent.KEYCODE_MEDIA_NEXT) }), 12)
        listOf("Hindi hits" to "latest Hindi songs", "Punjabi" to "latest Punjabi songs",
            "English pop" to "top English pop songs", "Lo-fi focus" to "lofi beats for focus",
            "Workout" to "workout music mix", "Old classics" to "old Hindi classic songs",
            "Devotional" to "devotional bhajans", "Sleep" to "calm sleep music").chunked(2).forEach { two ->
            add(row(*two.map { (name, words) ->
                card(name, "Tap to play", "speaker", "#B58AFF") { command("play $words") }
            }.toTypedArray()), 10)
        }
        val typed = { android.net.Uri.encode(query.text.toString().ifBlank { "top songs" }) }
        chips("Spotify" to { web("https://open.spotify.com/search/${typed()}") },
            "YouTube Music" to { web("https://music.youtube.com/search?q=${typed()}") })
    }

    private fun ottScreen() {
        subtitle.text = "OTT ACCESS • POPULAR NOW, BEST RATED FIRST"
        add(row(pill(if (!series) "■ Movies" else "Movies", "spark", "#6FD6FF") { series = false; feedFailed = ""; render() },
            pill(if (series) "■ Series" else "Series", "spark", "#B58AFF") { series = true; feedFailed = ""; render() }), 4)
        chips(*listOf("All", "Action", "Comedy", "Drama", "Thriller", "Sci-Fi", "Horror", "Animation").map { name ->
            val value = if (name == "All") "" else name
            (if (genre == value) "■ $name" else name) to { genre = value; feedFailed = ""; render() }
        }.toTypedArray(), bracket = false, top = 9)
        fun app(name: String, id: String, site: String) = pill(name, "lock", "#9FB0FF") {
            val launch = packageManager.getLaunchIntentForPackage(id)
            if (launch != null) startActivity(launch) else web(site)
        }
        add(row(app("Netflix", "com.netflix.mediaclient", "https://www.netflix.com"),
            app("Prime", "com.amazon.avod.thirdpartyclient", "https://www.primevideo.com"),
            app("Hotstar", "in.startv.hotstar", "https://www.hotstar.com")), 10)
        val isSeries = series
        val chosen = genre
        val key = "$isSeries/$chosen"
        val list = feed(key, shows, 6 * 3_600_000L) { Feeds.popular(isSeries, chosen) }
        if (list == null) { waiting(key); return }
        if (list.isEmpty()) add(card("Nothing found", "Try another genre.", "clock"), 10)
        list.forEach { item ->
            val rating = item.rating?.let { "IMDb $it" } ?: "No IMDb rating"
            add(card("$rating  •  ${item.name}", listOf(item.year, item.genres).filter { it.isNotBlank() }.joinToString("  •  "),
                "spark", HudDesign.AMBER) {
                AlertDialog.Builder(this).setTitle(item.name)
                    .setItems(arrayOf("Where to watch", "Open on IMDb", "Play trailer")) { _, which ->
                        when (which) {
                            0 -> web("https://www.justwatch.com/in/search?q=${android.net.Uri.encode(item.name)}")
                            1 -> web("https://www.imdb.com/title/${item.id}/")
                            else -> command("play ${item.name} ${item.year} official trailer")
                        }
                    }.show()
            }, 9)
        }
        add(text("Source: Cinemeta catalog, IMDb ratings as it reports them", 10.5f, "#8FA6BA")
            .apply { gravity = Gravity.CENTER }, 10)
    }

    private fun vortexScreen(missions: List<JSONObject>) {
        subtitle.text = "AUTONOMOUS MULTI-AGENT ORCHESTRATION"
        val on = Autopilot.on(this)
        val running = missions.lastOrNull { it.optString("status") in listOf("PLANNING", "RUNNING") }
        val agent = steps(running).firstOrNull { it.optString("status") == "RUNNING" }?.optString("agent").orEmpty()
        val completed = missions.count { it.optString("status") == "COMPLETED" }
        add(text("SYS_STATUS: ${if (on) "ACTIVE" else "IDLE"}  •  CYCLES: ${Autopilot.cycles(this)}  •  COMPLETED: $completed  •  APPROVAL GATE: ON",
            10.5f, "#7FE6C4").apply {
            gravity = Gravity.CENTER
            setSingleLine(true)
            background = shape("#0E2433", "#2E6A78", 6)
            setPadding(u(8), u(8), u(8), u(8))
        }, 6)
        fun state(name: String) = if (agent == name) "WORKING" else "idle"
        fun node(x: Float, y: Float, name: String, note: String, color: String) = listOf(
            ArtLabel(x, y, name, size = 14f, bold = true),
            ArtLabel(x, y + 15, note, color, 10.5f)
        )
        art(ArtView(this, R.drawable.hud_vortex, 119f, 266f, 637f, 868f,
            node(378f, 290f, "CORE", if (running == null) "SYS: IDLE" else "SYS: ACTIVE", "#7FE6D4") +
                node(199f, 508f, "RESEARCH", state("RESEARCH"), "#66E0CF") +
                node(532f, 470f, "PLANNING", if (running?.optString("status") == "PLANNING") "WORKING" else state("PLANNING"), "#8FC4FF") +
                node(584f, 611f, "CODING", state("CODING"), "#C3A0FF") +
                node(196f, 716f, "SECURITY", "RISK GATE: ON", "#7FB4FF") +
                node(526f, 775f, "FINANCE", state("FINANCE"), "#FFC56E"),
            listOf(
                ArtSpot(378f, 356f, 45f) { open("HOME") }, ArtSpot(199f, 457f, 45f) { open("SEARCH") },
                ArtSpot(532f, 417f, 45f) { open("MISSIONS") }, ArtSpot(583f, 560f, 45f) { open("CODE LAB") },
                ArtSpot(196f, 665f, 45f) { open("SECURITY") }, ArtSpot(526f, 723f, 45f) { open("FINANCE") }
            ), 378f, 570f, 185f), 4)
        hero?.busy = running != null
        permission()

        val task = running ?: missions.lastOrNull()
        val line = steps(task).take(4)
        val box = column(text("CURRENT MISSION: " + (task?.let { "\"${it.optString("goal").take(80)}\"" } ?: "None yet"), 11.5f, "#C9DCEC"))
        if (line.isNotEmpty()) box.addView(PipelineView(this, line.map {
            Triple(it.optString("agent"), it.optString("status", "PENDING"), "")
        }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(8) })
        box.background = shape("#0E1D2C", "#27445A")
        box.setPadding(u(14), u(12), u(14), u(8))
        box.setOnClickListener { open("MISSIONS") }
        add(box, 4)

        val queue = missions.count { it.optString("status") == "WAITING_FOR_APPROVAL" } + Autopilot.proposals(this).size
        add(row(
            card("Active tasks", "${active(missions).size}\n\nKnowledge graph\n${Graph.links(this).size} links", "target") { open("MISSIONS") },
            card("Approval queue", "$queue pending\n\nTimeline\n${Autopilot.events(this).lastOrNull() ?: "No events yet"}", "note", HudDesign.AMBER) {
                show("Timeline", (Autopilot.proposals(this).map { "Proposed: $it" } + Autopilot.events(this).takeLast(20)).joinToString("\n\n"))
            }), 10)
        add(card("Team (${Team.agents(this).size} new agents)", Team.agents(this).joinToString("\n") {
            "${it.optString("name")}: ${it.optString("job").take(80)}"
        }.ifEmpty { "No new agents yet." }, "people", HudDesign.PURPLE))
        chips("Run mission" to { open("MISSIONS") },
            (if (on) "Stop autopilot" else "Start autopilot") to { Autopilot.set(this, !on); render() },
            "Financial intel" to { open("FINANCE") }, "Knowledge graph" to { open("GRAPH") },
            "Rules" to { show("Approved rules", Autopilot.lessons(this).joinToString("\n\n")) },
            "Improve" to { command("find improvements") })
    }

    private fun testVoice() {
        if (WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
        val box = AlertDialog.Builder(this).setTitle("Voice test").setMessage("Starting…")
            .setPositiveButton("Close", null).show()
        // Give the voice service a moment to stop before the test line
        main.postDelayed({
            if (!isDestroyed) Providers.diagnose(this) { box.setMessage(it) }
        }, 600)
    }

    private fun voiceScreen() {
        subtitle.text = "VOICE MODE • REAL-TIME SPEECH HUB"
        val prefs = Brain.prefs(this)
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val locked = SpeakerId.enabled(this)
        val over = prefs.getBoolean("talk_over_v2", false)
        art(ArtView(this, R.drawable.hud_voice, 102f, 270f, 655f, 735f, listOf(
            ArtLabel(378f, 302f, "CORE • ${voiceState.uppercase()}", "#8FF0FF", 13f, bold = true, box = true),
            ArtLabel(133f, 378f, "MIC: ${if (mic) "ALLOWED" else "OFF"}\nVOICE LOCK: ${if (locked) "ON" else "OFF"}", size = 10f, align = -1, box = true),
            ArtLabel(623f, 624f, "AUDIO FOCUS: ON\nTALK-OVER: ${if (over) "ACTIVE" else "OFF"}", size = 10f, align = 1, box = true),
            ArtLabel(378f, 716f, "Tap orb to interrupt • Wake-word: \"HEY JARVIS\"", "#B9CFE0", 11.5f, box = true)
        ), listOf(ArtSpot(378f, 500f, 120f) { talk(WakeWordService.ACTION_INTERRUPT) }), 378f, 500f, 150f))
        hero?.busy = voiceState == WakeWordService.STATE_THINKING || voiceState == WakeWordService.STATE_SPEAKING

        val line = WaveView(this)
        wave = line
        val said = column(text("J.A.R.V.I.S.", 13f, "#7FE9FF", true),
            text("\"${voiceText.take(600)}\"", 13.5f).apply { setPadding(0, u(9), 0, u(10)) })
        said.addView(line, LinearLayout.LayoutParams(-1, u(34)))
        said.background = glowing("#0D1D2E", "#3C86A8")
        said.setPadding(u(19), u(17), u(19), u(14))
        add(said, 6, 14)
        add(card("Test voice", "Tap to hear a test line and see what is wrong.", "speaker", HudDesign.GREEN) { testVoice() }, 10)
        if (!mic) add(card("Microphone is off", "Tap to allow it.", "warn", HudDesign.AMBER) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }, 10)
        if (Providers.voiceError.isNotEmpty()) add(card("Online voice error", Providers.voiceError.take(160) +
            "\nThe phone's voice is used until this is fixed.", "warn", HudDesign.AMBER) { screen(KeysActivity::class.java) }, 10)
        if (locked) add(card("Voice lock is on", "It can reject your own voice. Tap to change it.", "voiceid", HudDesign.AMBER) {
            chat("@settings")
        }, 10)
        add(row(
            card("Voice Selector", "One Fish Audio voice for everything. Tap to change.", "wave") { screen(KeysActivity::class.java) },
            card("Voice Lock Security", if (locked) "On: answers only your voice" else "Off: answers any voice", "voiceid") { chat("@settings") }), 12)
        add(row(
            card("Speech-to-Text", "Android speech recognition on this phone", "text") { command("voice log") },
            card("Ambient Audio Ducking", "Lowers other apps while talking", "speaker") { open("SETTINGS") }), 10)
        chips("Interrupt" to { talk(WakeWordService.ACTION_INTERRUPT) }, "Change voice" to { screen(KeysActivity::class.java) },
            "Text chat" to { chat() }, "End session" to { talk(WakeWordService.ACTION_STANDBY) },
            "Talk" to { talk(WakeWordService.ACTION_TALK) }, "Voice log" to { command("voice log") })
    }

    private fun chatScreen() {
        subtitle.text = "CHAT • TEXT AND VOICE IN ONE PLACE"
        val lines = Brain.log.takeLast(24)
        if (lines.isEmpty()) add(card("No messages yet", "Type below, or tap the microphone.", "chat"), 10)
        lines.forEach { line ->
            val mine = line.startsWith("YOU: ")
            val words = line.substringBefore('\u0002').removePrefix("YOU: ").removePrefix("JARVIS: ")
            val bubble = text(words, 13.5f).apply {
                background = shape(if (mine) "#12354A" else "#0E1D2C", if (mine) "#3C86A8" else "#27445A", 12)
                setPadding(u(14), u(12), u(14), u(12))
                setTextIsSelectable(true)
            }
            body.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = if (mine) Gravity.END else Gravity.START
                topMargin = u(8)
                marginStart = u(if (mine) 70 else 18)
                marginEnd = u(if (mine) 18 else 40)
            })
        }
        if (busy) add(text("JARVIS is working…", 12f, "#8FA6BA"), 10)
        chips("Attach file" to { chat("@file") }, "Camera" to { chat("@camera") }, "Full history" to { chat() })
        if (!input.hasFocus()) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun missionScreen(missions: List<JSONObject>) {
        subtitle.text = "MISSION CONTROL • AUTONOMOUS EXECUTION HUB"
        val task = active(missions).lastOrNull() ?: missions.lastOrNull()
        val all = steps(task)
        add(text("Current Objective", 18f, HudDesign.WHITE, true), 12)
        add(text(task?.let { "Mission ID #${it.getLong("id") % 10000}: ${it.optString("goal").take(140)}" }
            ?: "No mission yet. Type an objective below.", 12f, "#9DB2C4"), 6)
        art(ArtView(this, R.drawable.hud_mission, 104f, 348f, 653f, 590f, coreX = 378f, coreY = 452f, coreRadius = 92f), 4)
        hero?.busy = task?.optString("status") == "RUNNING"
        // The timeline sits on the artwork, as in the design
        val shownSteps = all.take(5).map {
            Triple(it.optString("agent"), it.optString("status", "PENDING"), it.optString("task"))
        }.ifEmpty { listOf("PLANNING", "RESEARCH", "STRATEGY", "REVIEW", "RESULT").map { Triple(it, "PENDING", "") } }
        body.addView(PipelineView(this, shownSteps), LinearLayout.LayoutParams(-1, -2).apply { topMargin = -u(166); bottomMargin = u(48) })
        val done = all.count { it.optString("status") == "DONE" }
        val percent = if (all.isEmpty()) 0 else done * 100 / all.size
        add(FrameLayout(this).apply {
            addView(View(context).apply { setBackgroundColor(argb("#2A4358")) }, FrameLayout.LayoutParams(-1, maxOf(1, u(2))))
            addView(View(context).apply { setBackgroundColor(argb("#55DDFF")) }, FrameLayout.LayoutParams(u(520 * percent / 100), maxOf(1, u(3))))
        }, 4)
        add(text("PROGRESS: $percent%  •  STEPS: $done/${all.size}  •  STATUS: ${task?.optString("status") ?: "IDLE"}", 10.5f, "#8FA6BA")
            .apply { gravity = Gravity.CENTER }, 8)

        permission()
        add(text("Active Tasks & Sub-Agent Assignments", 17f, HudDesign.WHITE, true), 18)
        val marks = mapOf("RESEARCH" to "search", "PLANNING" to "calendar", "CODING" to "code", "REVIEW" to "shield")
        val cards = listOf("RESEARCH", "PLANNING", "CODING", "REVIEW").map { name ->
            val step = all.lastOrNull { it.optString("agent") == name }
            val state = step?.optString("status") ?: "IDLE"
            card("${name.lowercase().replaceFirstChar { it.uppercase() }} • ${state.lowercase().replaceFirstChar { it.uppercase() }}",
                step?.optString("task")?.take(110) ?: "No task in this mission.", marks.getValue(name),
                when (state) { "DONE" -> HudDesign.GREEN; "FAILED" -> HudDesign.RED; "PENDING" -> HudDesign.AMBER; else -> HudDesign.CYAN }) {
                screen(MissionsActivity::class.java)
            }
        }
        add(row(cards[0], cards[1]), 10)
        add(row(cards[2], cards[3]), 10)
        approval(missions)
        chips("New mission" to { fill("") }, "Mission history" to { screen(MissionsActivity::class.java) },
            "Pause all" to { active(missions).forEach { Missions.pause(this, it.getLong("id")) }; render() },
            "Audit log" to { show("Audit log", audit()) })
    }

    /** Live share prices for the strip, only with your own Finnhub key. */
    private fun prices() {
        if (!Vault.has(this, "finnhub") || System.currentTimeMillis() - quotesAt < 300_000) return
        quotesAt = System.currentTimeMillis()
        val tracked = Skills.watched(this).filter { it.optString("kind") == "stocks" }.map { it.optString("name").uppercase() }
        val symbols = (listOf(ticker.uppercase()) + tracked + listOf("AAPL", "AMD", "MSFT")).distinct().take(5)
        Thread {
            val found = symbols.mapNotNull { symbol ->
                Regex("\\(([+-][0-9.]+%)").find(Providers.quote(applicationContext, symbol))?.let { symbol to it.groupValues[1] }
            }
            main.post {
                quotes.clear()
                found.forEach { quotes[it.first] = it.second }
                if (!isDestroyed && tab == "FINANCE" && !input.hasFocus()) render()
            }
        }.start()
    }

    private fun financeScreen() {
        subtitle.text = "FINANCIAL INTELLIGENCE • SEC EDGAR & INSIDERS"
        prices()
        val box = field(ticker, "Ticker or company").apply {
            typeface = Typeface.DEFAULT_BOLD
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { ticker = s.toString().trim() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape("#101F30", "#335269", 10)
            setPadding(u(16), u(12), u(16), u(12))
            addView(icon("search", "#B9CFE0", 26))
            addView(column(text("ENTER TICKER OR COMPANY:", 10.5f, "#8FA6BA"), box.apply { setPadding(0, u(5), 0, 0) }),
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(14) })
            addView(icon("wave", "#6FD6FF", 28))
        }, 6)
        val strip = SpannableStringBuilder()
        quotes.forEach { (symbol, change) ->
            if (strip.isNotEmpty()) strip.append("  •  ")
            strip.append("$symbol ")
            val start = strip.length
            strip.append(change)
            strip.setSpan(ForegroundColorSpan(argb(if (change.startsWith("-")) HudDesign.RED else HudDesign.GREEN)),
                start, strip.length, 0)
        }
        add(text("", 12f, "#C9DCEC").apply {
            text = if (strip.isNotEmpty()) strip
                else if (Vault.has(context, "finnhub")) "Loading share prices…" else "Add a Finnhub key for live share prices"
            gravity = Gravity.CENTER
            setSingleLine(true)
            setBackgroundColor(argb("#0E2030"))
            setPadding(u(8), u(8), u(8), u(8))
            setOnClickListener { if (!Vault.has(context, "finnhub")) screen(KeysActivity::class.java) }
        }, 8, 0)
        val trades = { command("insider trades $ticker") }
        val filings = { command("filings $ticker") }
        val summary = { command("summarize annual report $ticker") }
        val risks = { command("risks for $ticker") }
        add(NetView(this, 344f, listOf(
            GraphNode(278f, 172f, 40f, "#5ADCFF", "", "${ticker.uppercase().take(8)}", tap = filings),
            GraphNode(352f, 58f, 13f, "#4FE3FF", "", "Filings 10-K / 10-Q", tap = filings),
            GraphNode(176f, 96f, 13f, "#FFBE55", "", "SEC Form 4:\nInsiders", tap = trades),
            GraphNode(403f, 168f, 13f, "#5AA8FF", "", "Risk check", tap = risks),
            GraphNode(178f, 250f, 13f, "#49E6C0", "", "Annual report\nsummary", tap = summary),
            GraphNode(344f, 278f, 13f, "#B58AFF", "", "Knowledge graph") { open("GRAPH") }
        )), 2, 0)
        add(row(
            card("SEC Filing Analyzer", "Summary of the latest 10-K or 10-Q", "doc", "#6FC4FF", click = summary),
            card("Insider Transaction Intelligence", "Form 4 filings: reported buys and sales", "chart", "#B58AFF", click = trades)), 6)
        add(row(
            card("Indian Markets (NSE/BSE)", "No NSE/BSE data source is connected yet", "globe", "#49E6C0"),
            card("Risk & Exposure Audit", "Four basic warning signs from yearly figures", "shield", HudDesign.AMBER, click = risks)), 10)
        chips("Compare tickers" to {
            val other = EditText(this).apply { hint = "Second company" }
            AlertDialog.Builder(this).setTitle("Compare $ticker with").setView(other)
                .setPositiveButton("Compare") { _, _ -> command("compare companies $ticker and ${other.text}") }
                .setNegativeButton("Cancel", null).show()
        }, "Insider trades" to trades, "Read 10-K/Q" to filings, "Knowledge graph" to { open("GRAPH") },
            "Research desk" to { screen(FinanceActivity::class.java) })
    }

    private fun graphScreen() {
        subtitle.text = "KNOWLEDGE GRAPH • ENTITY RELATIONSHIPS"
        val all = Graph.links(this)
        val links = if (filter.isEmpty()) all else all.filter {
            it.fromType.equals(filter, true) || it.toType.equals(filter, true)
        }
        val count = links.flatMap { listOf(it.from, it.to) }.groupingBy { it }.eachCount()
        val centre = picked.takeIf { it in count } ?: count.maxByOrNull { it.value }?.key.orEmpty()
        fun touching(name: String) = links.filter { it.from == name || it.to == name }
        fun other(link: Graph.Link, name: String) = if (link.from == name) link.to else link.from
        fun mark(name: String): String {
            val type = links.firstOrNull { it.from == name }?.fromType ?: links.firstOrNull { it.to == name }?.toType.orEmpty()
            return when {
                type.contains("person", true) || type.contains("insider", true) -> "person"
                type.contains("filing", true) -> "doc"
                type.contains("company", true) -> "nodes"
                else -> "link"
            }
        }
        fun pick(name: String): () -> Unit = { picked = name; render() }
        val colors = listOf("#FFBD58", "#4FD8FF", "#5AA8FF", "#B58AFF", "#49E6C0", "#9DB2C4")
        val nodes = ArrayList<GraphNode>()
        if (centre.isNotEmpty()) {
            nodes.add(GraphNode(278f, 262f, 27f, "#6FE6FF", "nodes", centre.take(22), tap = pick(centre)))
            val near = touching(centre).map { other(it, centre) }.distinct().filter { it != centre }.takeLast(6)
            near.forEachIndexed { i, name ->
                val angle = -2.4 + i * 6.283 / maxOf(near.size, 1)
                val x = 278f + 128f * cos(angle).toFloat()
                val y = 262f + 128f * sin(angle).toFloat()
                val color = colors[i % colors.size]
                val parent = nodes.size
                nodes.add(GraphNode(x, y, 20f, color, mark(name), name.take(18), 0,
                    touching(centre).first { other(it, centre) == name }.how.take(24), pick(name)))
                // Second ring: what this neighbour connects to
                touching(name).map { other(it, name) }.distinct().filter { it != centre && it !in near }.take(2)
                    .forEachIndexed { n, next ->
                        val turn = angle + if (n == 0) -0.34 else 0.34
                        nodes.add(GraphNode(278f + 222f * cos(turn).toFloat(), 262f + 212f * sin(turn).toFloat(), 14f, color,
                            mark(next), next.take(14), parent, tap = pick(next)))
                    }
            }
            add(NetView(this, 524f, nodes), 2, 0)
        } else add(card("No links yet", "Run Filings or Insiders on a company first. The graph is built from real results.", "nodes") {
            open("FINANCE")
        }, 10)

        val types = all.flatMap { listOf(it.fromType, it.toType) }.filter { it.isNotBlank() }.distinct().take(5)
        if (types.isNotEmpty()) chips(*types.map { type ->
            ((if (type == filter) "■ " else "□ ") + type) to { filter = if (filter == type) "" else type; render() }
        }.toTypedArray(), bracket = false, top = 4)
        if (centre.isNotEmpty()) add(row(
            card("Selected node: ${centre.take(18)}", touching(centre).takeLast(4).joinToString("\n") {
                "${it.how} → ${other(it, centre)}"
            }, "people") {
                show(centre, touching(centre).joinToString("\n\n") { "${it.from} → ${it.how} → ${it.to}" })
            },
            card("Cross-Entity Intelligence", "${count.size} entities and ${links.size} links" +
                count.filter { it.value > 1 && it.key != centre }.keys.take(3).joinToString(", ")
                    .let { if (it.isEmpty()) "" else "\nShared: $it" }, "link", HudDesign.PURPLE)), 10)
        chips("Explore graph" to { screen(GraphActivity::class.java) }, "Verify disclosures" to { open("FINANCE") },
            "Audit graph" to { show("Latest links", links.takeLast(30).joinToString("\n") { "${it.from} → ${it.how} → ${it.to}" }) },
            bracket = false)
    }

    private fun memoryScreen() {
        subtitle.text = "PERSISTENT COGNITIVE MEMORY BANK"
        val memories = Memory.get(this).all()
        val links = Graph.links(this).size
        val lessons = Autopilot.lessons(this)
        fun tag(x: Float, y: Float, words: String) = ArtLabel(x, y, words, "#C9DCEC", 10f, box = true)
        art(ArtView(this, R.drawable.hud_memory, 104f, 270f, 653f, 632f, listOf(
            tag(221f, 374f, "EPISODIC TRACES"), tag(556f, 372f, "USER PREFERENCES"),
            tag(218f, 548f, "FACTUAL GRAPH"), tag(555f, 563f, "AGENT LEARNED RULES")
        ), coreX = 378f, coreY = 458f, coreRadius = 118f))
        add(text("PERSISTENCE MATRIX  •  ${memories.size} SAVED  •  ${Autopilot.freeGb(this)} GB FREE", 10.5f, "#8FA6BA")
            .apply { gravity = Gravity.CENTER }, 2)
        add(row(
            card("User Preferences & Habits", "${memories.size} saved\n${memories.lastOrNull()?.second?.take(60) ?: "Say: remember that…"}",
                "people", "#4FE3D0", "#10262F", "#2B6A70") { show("Memories", memories.joinToString("\n\n") { it.second }) },
            card("Factual Knowledge Graph", "$links linked entities from SEC filings and research", "nodes", "#6FA8FF",
                "#10213A", "#2F558A") { open("GRAPH") }), 14)
        add(row(
            card("Autopilot Lessons & Rules", "${lessons.size} approved rules\n${lessons.lastOrNull()?.take(60).orEmpty()}",
                "spark", HudDesign.AMBER, "#251E18", "#7C5A2A") { show("Rules", lessons.joinToString("\n\n")) },
            card("Document & Context Cache", "${Skills.libraryCount(this)} library documents\n${Brain.log.size} chat lines",
                "doc", "#B58AFF", "#1E1934", "#5C438A") { command("my library") }), 10)

        val query = field("", "Search memory, entities, or rules…").apply {
            background = shape("#152537", "#34536B", 8)
            setPadding(u(14), u(12), u(14), u(12))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { view, _, _ ->
                show("Matches", Memory.get(context).find(view.text.toString()).joinToString("\n\n") { it.second })
                true
            }
        }
        val finder = column(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon("search", "#B9E8FF", 20))
            addView(text("SEARCH MEMORY BANK", 13f, HudDesign.WHITE, true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(9) })
        })
        finder.addView(query, LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(12) })
        finder.addView(text("RECENT MEMORIES:\n" + memories.takeLast(3).reversed().joinToString("\n") { "• \"${it.second.take(52)}\"" }
            .ifEmpty { "• none yet" }, 11f, "#8FA6BA").apply { setPadding(0, u(12), 0, 0) })
        finder.background = shape("#0E1D2C", "#27445A")
        finder.setPadding(u(15), u(14), u(15), u(14))
        add(finder, 10)
        chips("Search graph" to { open("GRAPH") }, "Import memories" to { command("open my files") },
            "Chat history" to { chat() }, "Audit log" to { show("Audit log", audit()) })
    }

    private fun searchScreen() {
        subtitle.text = "UNIVERSAL SEARCH • MULTI-PHASE WEB DISCOVERY"
        val query = field("", "Search web, filings, memory or code…").apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { view, _, _ -> command("search ${view.text}"); true }
        }
        val head = column(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape("#132539", "#4FD8FF", 9)
            setPadding(u(13), u(13), u(13), u(13))
            addView(icon("search", "#B9E8FF", 22))
            addView(query, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(10) })
        })
        val sources = LinearLayout(this)
        listOf("Web (Tavily)" to "search ", "SEC EDGAR" to "filings ", "Memory Bank" to "what do you remember about ",
            "Library" to "ask library ", "Code" to "write code to ").forEach { (name, start) ->
            sources.addView(text(name, 11f, "#C9DCEC").apply {
                background = shape("#14273A", "#33536C", 14)
                setPadding(u(10), u(7), u(10), u(7))
                setOnClickListener { fill(start) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = u(7) })
        }
        head.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sources) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(11) })
        head.background = shape("#0E1D2C", "#27445A")
        head.setPadding(u(11), u(11), u(11), u(11))
        add(head, 6)
        val state = if (busy) "WORKING" else "READY"
        fun phase(n: Int, x: Float, y: Float, name: String, color: String, align: Int) = listOf(
            ArtLabel(x, y, "Phase $n", color, 11.5f, align, true),
            ArtLabel(x, y + 15, name, size = 11.5f, align = align, bold = true),
            ArtLabel(x, y + 44, state, color, 10f, align)
        )
        art(ArtView(this, R.drawable.hud_search, 104f, 382f, 653f, 755f,
            phase(1, 256f, 482f, "Intent &\nEntities", "#6FD6FF", 1) +
                phase(2, 492f, 437f, "Multi-Query\nDispersal", "#6FD6FF", -1) +
                phase(3, 534f, 558f, "Source\nReading", "#4FE3A8", -1) +
                phase(4, 248f, 640f, "Fact\nVerification", HudDesign.AMBER, 1) +
                phase(5, 494f, 668f, "Synthesis &\nBriefing", "#4FE3A8", -1),
            coreX = 378f, coreY = 573f, coreRadius = 104f), 4)
        add(row(
            card("Synthesis Brief", "Ask a question above. The answer and its sources appear below.", "doc") { fill("search ") },
            card("Verified Sources (Tavily)", "Sources are listed with each answer", "globe") { open("SETTINGS") }), 6)
        add(row(
            card("Entities Extracted & Linked", "${Graph.links(this).size} links in the knowledge graph", "nodes") { open("GRAPH") },
            card("Cross-Verification Audit", "Add the word verify to cross-check claims", "checkring", HudDesign.GREEN) { fill("verify ") }), 10)
        chips("Tech news" to { command("latest news about technology in India") }, "Explore source graph" to { open("GRAPH") },
            "Send to mission hub" to { open("MISSIONS") }, bracket = false)
    }

    private fun securityScreen(missions: List<JSONObject>) {
        subtitle.text = "SECURITY GATE • RISK CLASSIFICATION & AUDIT"
        fun ring(y: Float, head: String, words: String, color: String) = listOf(
            ArtLabel(378f, y, head, color, 11.5f, bold = true),
            ArtLabel(378f, y + 13, words, "#D5E2EE", 10f)
        )
        val pending = missions.count { it.optString("status") in listOf("WAITING_FOR_APPROVAL", Missions.ASK) }
        art(ArtView(this, R.drawable.hud_security, 88f, 250f, 668f, 690f,
            listOf(ArtLabel(378f, 492f, "RISK GATEWAY:\nOPERATIONAL", "#8FE9FF", 11.5f, bold = true),
                ArtLabel(660f, 318f, "• ASK BEFORE TASKS\n• EXACT-TEXT APPROVAL\n• NEW KEYS ENCRYPTED\n• PENDING: $pending", "#B9CFE0", 9.5f, 1)) +
                ring(537f, "LOW RISK: AUTO-PERMITTED", "(Web search, read, save a new report)", "#5FF0A8") +
                ring(580f, "MEDIUM RISK: CONFIRMATION", "(Running a new task)", "#FFBD58") +
                ring(627f, "HIGH RISK: APPROVAL MANDATORY", "(Sharing results, sending automation)", "#FF7A70"),
            coreX = 378f, coreY = 420f, coreRadius = 95f))
        val before = body.childCount
        permission()
        if (!approval(missions) && Missions.needingPermission(this) == null) add(card("No approval waiting",
            "Deleting files, sending messages, installing and spending money are not available to autopilot.",
            "checkring", HudDesign.GREEN, "#10241F", "#2B7A5A"), if (body.childCount > before) 10 else 2)
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        add(row(
            card("Risk Evaluation Log", Autopilot.events(this).takeLast(4).joinToString("\n") { "• ${it.take(70)}" }
                .ifEmpty { "No events yet." }, "checkring") { show("Audit log", audit()) },
            card("Access Tokens & Privacy", "• Microphone: ${if (mic) "allowed" else "off"}\n" +
                "• Over other apps: ${if (Settings.canDrawOverlays(this)) "allowed" else "off"}\n" +
                "• Added keys: encrypted\n• Gemini/Tavily: app storage", "lock") { screen(KeysActivity::class.java) }), 10)
        chips("Audit log" to { show("Audit log", audit()) },
            "Security policies" to { show("Policy", "Low risk runs by itself. A new task needs your permission. Sharing or sending needs approval of the exact text.") },
            "Access tokens" to { screen(KeysActivity::class.java) }, "Scan system" to { command("background check") })
    }

    private fun settingsScreen() {
        subtitle.text = "SYSTEM SETTINGS & COGNITIVE DIAGNOSTICS"
        val prefs = Brain.prefs(this)
        val strong = prefs.getString("smart_model", "gemini-3.8-flash").orEmpty()
        val fast = prefs.getString("model", "gemini-3.5-flash-lite").orEmpty()
        val talkOver = prefs.getBoolean("talk_over_v2", false)
        art(ArtView(this, R.drawable.hud_settings, 103f, 246f, 653f, 492f, listOf(
            ArtLabel(266f, 296f, "PRIMARY REASONING:\n$strong", size = 9.5f, align = 1),
            ArtLabel(484f, 276f, "FALLBACK:\n$fast", size = 9.5f, align = -1),
            ArtLabel(266f, 444f, "WAKE-WORD ENGINE:\nOPENWAKEWORD", size = 9.5f, align = 1),
            ArtLabel(482f, 444f, "TALK-OVER:\n${if (talkOver) "ACTIVE" else "OFF"}", size = 9.5f, align = -1)
        ), coreX = 378f, coreY = 372f, coreRadius = 78f))
        add(text("BATTERY: ${Autopilot.battery(this)}%  •  FREE: ${Autopilot.freeGb(this)} GB", 10f, "#8FA6BA")
            .apply { gravity = Gravity.CENTER }, 0)

        fun section(name: String) = column(text(name, 15f, HudDesign.WHITE, true).apply { setPadding(0, 0, 0, u(8)) }).apply {
            background = shape("#0F1D2C", "#2B465C")
            setPadding(u(13), u(12), u(13), u(12))
        }
        fun LinearLayout.line(name: String, value: String, on: Boolean?, click: () -> Unit) {
            addView(View(context).apply { setBackgroundColor(argb("#1F3548")) }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, u(10), 0, u(10))
                addView(text("$name: [ $value ]", 12.5f), LinearLayout.LayoutParams(0, -2, 1f))
                if (on != null) addView(FrameLayout(context).apply {
                    background = shape(if (on) "#1E6C8C" else "#1B2A3A", if (on) "#6FE0FF" else "#41566A", 11)
                    addView(View(context).apply { this.background = shape(if (on) "#C8F6FF" else "#8AA0B4", "#FFFFFF", 9) },
                        FrameLayout.LayoutParams(u(18), u(18), Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START)
                            .apply { marginStart = u(2); marginEnd = u(2) })
                }, LinearLayout.LayoutParams(u(42), u(22)))
                setOnClickListener { click() }
            })
        }
        fun model(name: String, key: String, value: String) {
            val box = EditText(this).apply { setText(value) }
            AlertDialog.Builder(this).setTitle(name).setView(box).setPositiveButton("Save") { _, _ ->
                prefs.edit().putString(key, box.text.toString().trim()).apply(); render()
            }.setNegativeButton("Cancel", null).show()
        }
        fun saved(key: String) = if (prefs.getString(key, "").isNullOrBlank()) "missing" else "saved"
        val routing = section("Model Routing Configuration")
        routing.line("Primary Reasoning Engine", strong, null) { model("Strong model", "smart_model", strong) }
        routing.line("Fallback Model", fast, null) { model("Fast model", "model", fast) }
        routing.line("Gemini key ${saved("gemini")} • Tavily key", saved("tavily"), null) { chat("@settings") }
        routing.line("More API keys", "add or test", null) { screen(KeysActivity::class.java) }
        add(routing, 8)

        fun LinearLayout.flag(name: String, key: String, fallback: Boolean) {
            val on = prefs.getBoolean(key, fallback)
            line(name, if (on) "ON" else "OFF", on) { prefs.edit().putBoolean(key, !on).apply(); render() }
        }
        val agents = section("Autonomous Agent Permissions & Risk Gate")
        val auto = Autopilot.on(this)
        agents.line("Autopilot Mode", if (auto) "ON" else "OFF", auto) { Autopilot.set(this, !auto); render() }
        agents.flag("Talk-Over Voice Interruption", "talk_over_v2", false)
        agents.flag("Listen When App Opens", "auto_listen", true)
        agents.line("High-Risk Actions", "ALWAYS ASK", null) { open("SECURITY") }
        add(agents, 10)

        val system = section("System Automation & Background Service")
        system.flag("Quiet Mode", "quiet", false)
        system.flag("Offline Mode", "offline", false)
        add(system, 10)

        val test = column(text("DIAGNOSTIC TEST: [ RUN SYSTEM CHECK ]", 13f, HudDesign.GREEN, true),
            text("Mic • Wake word • Web search • SEC feed • Voice • Memory", 10.5f, "#8FA6BA").apply { setPadding(0, u(7), 0, 0) })
        test.background = shape("#0F2224", "#2B6A58")
        test.setPadding(u(13), u(12), u(13), u(12))
        test.setOnClickListener { command("run diagnostics") }
        add(test, 10)
        chips("Self test" to { command("self test") }, "Background check" to { command("background check") },
            "Voice log" to { command("voice log") })
    }
    private fun show(title: String, value: String) =
        AlertDialog.Builder(this).setTitle(title).setMessage(value.ifEmpty { "Nothing yet." })
            .setPositiveButton("Close", null).show()

    private fun audit() = Missions.all(this).takeLast(5).joinToString("\n\n") { task ->
        val log = task.optJSONArray("log") ?: JSONArray()
        task.optString("goal") + "\n" + (0 until log.length()).joinToString("\n") { log.getString(it) }
    } + "\n\n" + Autopilot.events(this).takeLast(15).joinToString("\n")

    /** Fills the input bar so you only type the missing part. */
    private fun fill(start: String) {
        input.setText(start)
        input.setSelection(start.length)
        input.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, 0)
    }

    private fun skillsScreen() {
        subtitle.text = "SKILLS · 10 NEW ABILITIES"
        add(card("Tap a card", "Cards ending in … fill the bar below; finish the line and press send.", "spark"), 4)
        add(card("Learn a new skill…", "JARVIS writes it, tests it and asks before installing", "spark", HudDesign.PURPLE) {
            fill("learn a skill that ")
        }, 10)
        SkillFactory.installed(this).forEach { skill ->
            add(card(skill.optString("trigger"), skill.optString("description"), accent = HudDesign.PURPLE) {
                fill(skill.optString("trigger") + " ")
            }, 10)
        }
        add(row(card("Track a stock…", "New SEC filing alerts") { fill("track stock ") },
            card("Track a topic…", "New headline alerts", accent = HudDesign.BLUE) { fill("track topic ") }), 10)
        add(row(card("Library (${Skills.libraryCount(this)})", "Show saved documents", accent = HudDesign.PURPLE) { command("my library") },
            card("Ask library…", "Answers from your documents", accent = HudDesign.PURPLE) { fill("ask library ") }), 10)
        add(row(card("Study…", "Makes flashcards", accent = HudDesign.GREEN) { fill("study ") },
            card("Quiz me", "${Skills.cardCount(this)} cards saved", accent = HudDesign.GREEN) { command("quiz me") }), 10)
        add(row(card("Focus 25", "Timer with alert", accent = HudDesign.AMBER) { command("focus 25") },
            card("Budget", "Month's spending", accent = HudDesign.AMBER) { command("my budget") }), 10)
        add(row(card("Phone vitals", "Heat, RAM, storage") { command("vitals") },
            card("Translate…", "Any language", accent = HudDesign.BLUE) { fill("translate to hindi: ") }), 10)
        add(row(card("Self-test", "What works, what fails", accent = HudDesign.RED) { command("self test") },
            card("Review my day", "Missions, focus, money", accent = HudDesign.GREEN) { command("review my day") }), 10)
        chips("Show answer" to { command("show answer") }, "Got it" to { command("got it") },
            "Missed it" to { command("missed it") }, "Watchlist" to { command("my watchlist") },
            "Check now" to { command("check watchlist") }, "Stop focus" to { command("stop focus") })
    }

    private fun codeScreen() {
        subtitle.text = "CODING AGENT • AUTONOMOUS DEVELOPMENT LAB"
        val written = answers.remove("CODE LAB")
        if (written != null) answers["CODE LAB"] = written
        art(ArtView(this, R.drawable.hud_code, 102f, 258f, 655f, 628f, listOf(
            ArtLabel(128f, 335f, "com/jarvis/wakeword/\nCode Lab", size = 10f, align = -1, box = true),
            ArtLabel(628f, 322f, if (busy) "WRITING CODE…" else "READY", "#7FF0D0", 10f, 1, box = true),
            ArtLabel(132f, 551f, "Kotlin / Android", size = 10f, align = -1, box = true),
            ArtLabel(628f, 544f, "BUILD: GITHUB ACTIONS\nPHONE TESTS: NONE\nSTATUS: NOT VERIFIED", "#B9CFE0", 9.5f, 1, box = true)
        ), coreX = 378f, coreY = 445f, coreRadius = 125f))
        val box = column(
            text("Latest code • not built or tested", 12f, "#C9DCEC", true),
            text(written?.takeIf { it != "Working…" }?.take(4000)
                ?: "Describe what you need in the bar below.\nThe coding agent writes it here.", 11.5f, "#B9E8D8").apply {
                typeface = Typeface.MONOSPACE
                setPadding(0, u(12), 0, 0)
                setTextIsSelectable(true)
            })
        box.background = shape("#0B1724", "#2B465C")
        box.setPadding(u(14), u(13), u(14), u(14))
        answerView = box
        add(box, 8)
        add(row(
            card("Unit & Integration Tests", "No automated tests in this app yet", "checkring", HudDesign.AMBER),
            card("Sandbox & Security Gate", "The agent only writes text. It cannot run or push code.", "shield", HudDesign.GREEN)), 10)
        chips("Copy" to {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("code", answers["CODE LAB"].orEmpty()))
        }, "Save" to {
            val value = answers["CODE LAB"]
            if (value != null && !busy) {
                val ok = Extras.download(this, "jarvis-code-${System.currentTimeMillis()}.txt", "text/plain") { it.write(value.toByteArray()) }
                show("Save", if (ok) "Saved in Downloads." else "Could not save.")
            }
        }, "Self test" to { command("self test") })
    }
}
