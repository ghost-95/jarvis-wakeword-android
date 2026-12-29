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
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/** The one JARVIS interface. */
class HudActivity : Activity() {

    companion object {
        var visible = false
        /** Five tabs. Every screen sits under one of them. */
        /** Five phone-first destinations. Secondary tools remain in the Agents hub and drawer. */
        private val GROUPS = linkedMapOf(
            "HOME" to listOf("HOME"),
            "AGENTS" to listOf("AGENTS", "SEARCH", "MISSIONS", "VORTEX", "SECURITY", "GRAPH", "MEMORY", "SKILLS", "CODE LAB", "SPORTS"),
            "COMMUNICATION" to listOf("CHAT", "VOICE"),
            "FINANCIAL" to listOf("FINANCE"),
            "SETTINGS" to listOf("SETTINGS"))
        private val TABS = GROUPS.values.flatten()
        private val NAMES = mapOf(
            "AGENTS" to "AGENTS", "VOICE" to "VOICE", "CHAT" to "CHAT",
            "VORTEX" to "AUTOPILOT", "MISSIONS" to "MISSIONS", "FINANCE" to "FINANCE",
            "GRAPH" to "KNOWLEDGE GRAPH", "SECURITY" to "SECURITY")
        private val quotes = LinkedHashMap<String, String>()
        private var quotesAt = 0L
        private var report: Startup.Report? = null
        private var greeting = ""
        private var bootedAt = 0L
        private var sport = "Cricket"
        private val matches = HashMap<String, kotlin.Pair<Long, List<Feeds.Match>>>()
    }

    private lateinit var root: FrameLayout
    private var checking = false
    private var loading = ""
    private var feedError = ""
    private var feedFailed = ""

    private val attachments = mutableListOf<Attachment>()
    private var photo: android.net.Uri? = null
    private var describeNext = false
    private lateinit var fileChip: TextView

    private fun attach(file: Attachment?) {
        attachments.clear()
        if (file != null) attachments.add(file)
        updateAttachmentChip()
    }

    private fun attachBatch(files: List<Attachment>) {
        attachments.clear()
        attachments.addAll(files.take(20))
        updateAttachmentChip()
    }

    private fun updateAttachmentChip() {
        val count = attachments.size
        fileChip.text = when {
            count == 0 -> ""
            count == 1 -> "📎 ${attachments.first().name}   ·   tap to remove"
            else -> "📎 $count files attached   ·   tap to remove"
        }
        fileChip.visibility = if (count == 0) View.GONE else View.VISIBLE
    }

    private fun attachUris(uris: List<android.net.Uri>) {
        val selected = uris.distinct().take(20)
        if (selected.isEmpty()) return

        fileChip.text = "Preparing ${selected.size} file(s)…"
        fileChip.visibility = View.VISIBLE

        Thread {
            val result = runCatching {
                selected.map { Attach.read(applicationContext, it) }
            }
            main.post {
                if (isDestroyed) return@post
                result.onSuccess { ready ->
                    attachBatch(ready)
                    open("CHAT")
                    if (ready.size == 1 && describeNext) {
                        describeNext = false
                        input.setText("Describe this photo and identify any recognisable location or landmarks.")
                        submit()
                    }
                }.onFailure {
                    attach(null)
                    show("Attachment failed", it.message ?: "Could not read the selected files.")
                }
            }
        }.start()
    }

    private fun attachFrom(uri: android.net.Uri) {
        // Cloud files and photos can be slow to read
        Thread {
            val result = runCatching { Attach.read(applicationContext, uri) }
            main.post {
                if (isDestroyed) return@post
                result.onSuccess {
                    open("CHAT")
                    attach(it)
                    if (describeNext) {
                        describeNext = false
                        input.setText("Describe this photo.")
                        submit()
                    }
                }.onFailure { show("Could not attach", it.message.orEmpty()) }
            }
        }.start()
    }

    private fun addMenu() {
        val items = arrayOf("Take a photo", "Choose up to 20 files", "Share a folder", "Add offline brain model", "Import memories")
        AlertDialog.Builder(this).setItems(items) { _, choice ->
            perform(listOf("@camera", "@file", "@folder", "@model", "@memories")[choice])
        }.show()
    }

    private fun pick(code: Int, intent: Intent) {
        runCatching { @Suppress("DEPRECATION") startActivityForResult(intent, code) }
            .onFailure { show("Not available", "No app on this phone can do that.") }
    }

    private fun documents() = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)

    private fun takePhoto() {
        if (Build.VERSION.SDK_INT < 29) return show("Camera", "The camera needs Android 10 or later.").let { }
        runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "jarvis-${System.currentTimeMillis()}.jpg")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            photo = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            pick(4, Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photo)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        }.onFailure { show("Camera", "Could not open the camera.") }
    }

    private fun voiceLock() = Dialogs.voiceLock(this, { talk(WakeWordService.ACTION_STOP) }, { standby() })

    /** Things asked for by voice, the widget, the plus button or a card. */
    private fun perform(action: String) {
        when (action) {
            "@file" -> pick(3, documents())
            "@camera" -> { describeNext = true; takePhoto() }
            "@folder" -> pick(5, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
            "@model" -> pick(6, documents())
            "@memories" -> pick(2, documents())
            "@settings" -> Dialogs.keys(this) { render() }
            "@talk" -> talk(WakeWordService.ACTION_TALK)
            "@vortex" -> open("VORTEX")
            "@hud" -> open("HOME")
            "@missions" -> open("MISSIONS")
            else -> if (action.startsWith("@doc:")) {
                val uri = android.net.Uri.parse(action.removePrefix("@doc:"))
                // Only files inside the folder the user shared
                val folder = Brain.prefs(this).getString("folder", null)
                if (folder != null && uri.scheme == "content" && uri.toString().startsWith("$folder/")) attachFrom(uri)
            }
        }
    }

    /** A request that arrived with the intent which opened the screen. */
    private fun receive(source: Intent) {
        source.getStringExtra("screen")?.let { source.removeExtra("screen"); open(it) }
        if (source.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val stream = source.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            val shared = source.getStringExtra(Intent.EXTRA_TEXT)
            source.action = null
            open("CHAT")
            // Only accept content links, never a path into the app's own files
            if (stream != null && stream.scheme == "content") attachFrom(stream)
            else if (shared != null) attach(Attachment("shared text", "text/plain", null, shared.take(20000)))
            return
        }
        val action = source.getStringExtra("action") ?: return
        source.removeExtra("action")
        main.post { if (!isDestroyed) perform(action) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4) {
            val taken = photo ?: return
            photo = null
            if (resultCode == RESULT_OK) attachFrom(taken)
            else {
                describeNext = false
                contentResolver.delete(taken, null, null) // remove the empty entry
            }
            return
        }
        if (resultCode != RESULT_OK) return

        if (requestCode == 3) {
            val selected = mutableListOf<android.net.Uri>()
            data?.clipData?.let { clip ->
                for (i in 0 until minOf(clip.itemCount, 20)) {
                    clip.getItemAt(i).uri?.let { selected.add(it) }
                }
            }
            if (selected.isEmpty()) data?.data?.let { selected.add(it) }
            if (selected.isEmpty()) return
            attachUris(selected)
            return
        }

        val file = data?.data ?: return
        when (requestCode) {
            5 -> {
                contentResolver.takePersistableUriPermission(file, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                Brain.prefs(this).edit().putString("folder", file.toString()).apply()
                show("Folder shared", "Say: list files.")
            }
            6 -> {
                show("Importing", "Keep JARVIS open for a few minutes.")
                Thread {
                    val message = Offline.install(applicationContext, file)
                    main.post { if (!isDestroyed) show("Offline brain", message) }
                }.start()
            }
            2 -> show("Memories", runCatching {
                val json = contentResolver.openInputStream(file)!!.bufferedReader().use { it.readText() }
                "Imported ${Memory.get(this).importJson(json)} memories."
            }.getOrDefault("Could not import that file."))
        }
    }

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
        photo?.let { out.putString("photo", it.toString()) }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        Brain.onChange = { if (!isDestroyed) render() }
        JarvisStorageGuardian.onAppVisible(this)
        val filter = IntentFilter(WakeWordService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voice, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(voice, filter)
        main.post(refresh)
        // A fresh system check and greeting on opening, and again after ten minutes away
        if (!checking && (report == null || SystemClock.elapsedRealtime() - bootedAt > 600_000)) boot()
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null
        main.removeCallbacks(refresh)
        runCatching { unregisterReceiver(voice) }
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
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
        val selectedFiles = attachments.toList()
        if (words.isEmpty() && selectedFiles.isEmpty()) return
        if (busy) return
        input.setText("")
        if (selectedFiles.isNotEmpty()) {
            attach(null)
            if (tab != "CHAT") open("CHAT")
            val question = words.ifEmpty { "Analyse the attached files and explain the important information." }
            command(question) {
                if (selectedFiles.size == 1) {
                    Brain.reply(applicationContext, question, selectedFiles.first())
                } else {
                    Brain.replyFiles(applicationContext, question, selectedFiles)
                }
            }
            return
        }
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
        "${Autopilot.on(this)} ${Brain.log.size} ${Graph.links(this).size} ${Team.pending(this)} ${Team.agents(this).size}"


    // ---------- sizes and text, measured on the design images ----------

    /** The design is sized to the short side of the screen, and never wider than a small tablet. */
    private val contentWidth by lazy {
        val screen = resources.displayMetrics
        minOf(screen.widthPixels, screen.heightPixels, (600 * screen.density).toInt())
    }
    private val k by lazy { contentWidth / DESIGN_WIDTH }
    private fun u(v: Number) = (v.toFloat() * k).toInt()

    private fun text(value: String, size: Float = 13f, color: String = HudDesign.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k * 1.18f)
            setTextColor(argb(color))
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            includeFontPadding = false
            setHorizontallyScrolling(false)
            breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
            setLineSpacing(4 * k, 1.04f)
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
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        clipChildren = false
        clipToPadding = false
        isBaselineAligned = false
        views.forEachIndexed { i, view ->
            view.minimumWidth = 0
            addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) marginStart = u(gap)
            })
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
            topMargin = u(top); marginStart = u(side); marginEnd = u(side)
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
            val head = text(title, 15.5f, HudDesign.WHITE, true)
            if (mark.isEmpty()) addView(head) else addView(LinearLayout(this@HudActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(icon(mark, accent, 24))
                addView(head, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(9) })
            })
            addView(text(value, 13.2f, "#9DB2C4").apply { setPadding(0, u(7), 0, 0) })
            if (click != null) setOnClickListener { click() }
        }

    private fun pill(title: String, mark: String, color: String, click: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = shape("#101F30", "#2C4A62", 9)
        setPadding(u(12), u(13), u(8), u(13))
        addView(icon(mark, color, 22))
        addView(text(title, 14.5f), LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(10) })
        setOnClickListener { click() }
    }

    /** The bracketed buttons along the bottom of the design screens. They scroll sideways. */
    private fun chips(vararg items: kotlin.Pair<String, () -> Unit>, bracket: Boolean = true, top: Number = 12) {
        val line = LinearLayout(this).apply { setPadding(u(18), 0, u(18), 0) }
        items.forEach { (name, click) ->
            val warn = name.startsWith("End") || name.startsWith("Reject") || name.startsWith("Deny") || name.startsWith("Stop")
            line.addView(text(if (bracket) "[ ${name.uppercase()} ]" else name.uppercase(), 13.5f,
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
        val view = text(answer, 14.5f).apply {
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
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 17.5f * k)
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
        window.statusBarColor = argb("#0A1420")
        window.navigationBarColor = argb("#070E18")

        title = text("J.A.R.V.I.S.", 28f, "#8FE9FF").apply {
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.orbitron)
            letterSpacing = 0.06f
            setShadowLayer(14 * k, 0f, 0f, argb("#2FCBFF"))
            setSingleLine(true)
        }
        subtitle = text("", 12.5f, "#8FA6BA").apply { gravity = Gravity.CENTER; setSingleLine(true) }
        rightButton = FrameLayout(this)
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(18), u(8), u(18), u(6))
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
            clipChildren = false
            clipToPadding = false
            setPadding(0, 0, 0, u(24))
        }
        scroll = ScrollView(this).apply {
            addView(body)
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        input = field("", "").apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 16.5f * k)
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
                setOnClickListener { addMenu() }
            }, LinearLayout.LayoutParams(u(43), u(43)))
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(12); marginEnd = u(8) })
            addView(IconView(context, "mic", "#8FEBFF", 0.42f, "#1D7FA8", "#8FEBFF", glow = true).apply {
                setOnClickListener { talk(WakeWordService.ACTION_TALK) }
            }, LinearLayout.LayoutParams(u(54), u(54)))
            addView(IconView(context, "send", "#9FB8CC", 0.46f, "#1A2A3D").apply {
                setOnClickListener { submit() }
            }, LinearLayout.LayoutParams(u(43), u(43)).apply { marginStart = u(5) })
        }
        val screenView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(argb("#0A1421"), argb("#070E19"), argb("#060C16")))
            addView(header)
            addView(View(context).apply { setBackgroundColor(argb("#1C3346")) }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            fileChip = text("", 12.5f, "#8FE9FF").apply {
                visibility = View.GONE
                setPadding(u(20), u(6), u(20), u(2))
                setOnClickListener { attach(null) }
            }
            addView(fileChip)
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(12), u(6), u(12), u(5)) })
            // Primary navigation stays at the bottom, where it is reachable by thumb.
            addView(tabs, LinearLayout.LayoutParams(-1, -2))
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(argb("#070E19"))
            addView(screenView, FrameLayout.LayoutParams(
                if (resources.displayMetrics.widthPixels > contentWidth) contentWidth else -1, -1, Gravity.CENTER_HORIZONTAL))
        }
        // The window never slides up for the keyboard, so both headers stay in place
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        // Keeps clear of the status bar, the buttons and the keyboard
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener { view, insets ->
            val space = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.displayCutout())
            view.setPadding(space.left, space.top, space.right, space.bottom)
            android.view.WindowInsets.CONSUMED
        } else root.fitsSystemWindows = true
        setContentView(root)
        photo = state?.getString("photo")?.let { android.net.Uri.parse(it) }
        render()
        Dialogs.crash(this)
        if (state == null) receive(intent)
    }

    private fun menu(anchor: View) {
        val dialog = android.app.Dialog(this)
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(argb("#B9000812"))
            setOnClickListener { dialog.dismiss() }
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape("#091522", "#31516A", 0)
            setPadding(u(19), u(24), u(15), u(18))
            elevation = u(18).toFloat()
            setOnClickListener { }
        }

        panel.addView(text("J.A.R.V.I.S.", 22f, "#8FE9FF", true).apply {
            typeface = resources.getFont(R.font.orbitron)
        })
        panel.addView(text("PERSONAL INTELLIGENCE SYSTEM", 9.5f, "#819CB2").apply {
            setPadding(0, u(7), 0, u(18))
        })
        panel.addView(View(this).apply {
            setBackgroundColor(argb("#29465D"))
        }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))

        GROUPS.forEach { (groupName, pages) ->
            panel.addView(text(groupName, 10f, "#5BCBEF", true).apply {
                setPadding(u(5), u(19), 0, u(8))
            })
            pages.forEach { page ->
                val selected = page == tab
                val label = NAMES[page] ?: page
                val item = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = if (selected)
                        shape("#12364B", "#4FD8FF", 10)
                    else
                        shape("#0D1B2A", "#172C3D", 10)
                    setPadding(u(12), u(12), u(10), u(12))
                    addView(text(
                        if (selected) "●" else "○", 11f,
                        if (selected) "#7DE8FF" else "#66849B"
                    ))
                    addView(text(label, 12.5f,
                        if (selected) "#E1F8FF" else "#C2D3E1", selected),
                        LinearLayout.LayoutParams(0, -2, 1f).apply {
                            marginStart = u(12)
                        })
                    setOnClickListener {
                        dialog.dismiss()
                        open(page)
                    }
                }
                panel.addView(item, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = u(6)
                })
            }
        }

        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        panel.addView(text("SYSTEM STATUS", 9.5f, "#5BCBEF", true))
        panel.addView(text(
            if (busy) "● PROCESSING REQUEST" else "● READY",
            11f, if (busy) "#E7B75B" else "#65D9A8", true
        ).apply { setPadding(u(4), u(8), 0, u(5)) })

        overlay.addView(panel, FrameLayout.LayoutParams(
            minOf((resources.displayMetrics.widthPixels * 0.84f).toInt(), u(360)),
            -1, Gravity.START
        ))

        dialog.setContentView(overlay)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setLayout(-1, -1)
            setGravity(Gravity.START)
        }
        dialog.show()
        dialog.window?.setLayout(-1, -1)
    }

    private fun drawTabs(missions: List<JSONObject>) {
        tabs.removeAllViews()
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.gravity = Gravity.CENTER
        tabs.setPadding(u(5), u(7), u(5), u(7))
        tabs.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(argb("#151D32"), argb("#0B1423"))
        ).apply {
            cornerRadii = floatArrayOf(u(17).toFloat(), u(17).toFloat(), u(17).toFloat(), u(17).toFloat(),
                0f, 0f, 0f, 0f)
            setStroke(maxOf(1, u(1)), argb("#344B70"))
        }

        val destinations = listOf(
            Triple("HOME", "⌂", "HOME"),
            Triple("AGENTS", "✧", "AGENTS"),
            Triple("COMMUNICATION", "◉", "TALK"),
            Triple("FINANCIAL", "⌁", "FINANCE"),
            Triple("SETTINGS", "⚙", "SYSTEM")
        )
        val selectedGroup = GROUPS.entries.firstOrNull { tab in it.value }?.key ?: "HOME"

        destinations.forEach { (destination, glyph, label) ->
            val selected = destination == selectedGroup
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(u(2), u(4), u(2), u(3))
                isClickable = true
                isFocusable = true
                background = if (selected) shape("#202B49", "#6C78C8", 12, 1.2f)
                    else shape("#00000000", "#00000000", 12, 0f)
                addView(text(glyph, 22f, if (selected) "#A8E9FF" else "#8295B5", selected).apply {
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, u(28)))
                addView(text(label, 10.5f, if (selected) "#D9F6FF" else "#8FA2BC", selected).apply {
                    gravity = Gravity.CENTER
                    setSingleLine(true)
                }, LinearLayout.LayoutParams(-1, u(19)))
                contentDescription = label
                setOnClickListener {
                    val destinationPages = GROUPS[destination] ?: return@setOnClickListener
                    open(destinationPages.first())
                }
            }
            tabs.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = u(2)
                marginEnd = u(2)
            })
        }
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
            "VOICE" -> "Speak now… J.A.R.V.I.S. is listening"
            else -> "Ask J.A.R.V.I.S.… (or say \"Hey JARVIS\")"
        }
        corner()
        drawTabs(missions)
        when (tab) {
            "HOME" -> home(missions)
            "AGENTS" -> agentsScreen()
            "SPORTS" -> sportsScreen()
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

    /*** Specialist directory. Each card opens the existing working feature screen. */
    private fun agentsScreen() {
        subtitle.text = "THE NETWORK • SPECIALIST SYSTEMS"
        add(card("THE NETWORK", "Seven focused systems. JARVIS coordinates them and routes work to the right specialist.",
            "spark", "#B7A7FF", "#15172B", "#514A85"), 5)
        add(row(
            card("FRIDAY", "Voice, speech and hands-free communication", "chat", "#8FE9FF") { open("VOICE") },
            card("XAVIER", "Research, universal search and verification", "search", "#B9A7FF") { open("SEARCH") }
        ), 9)
        add(row(
            card("ROCKET", "Coding, engineering and app development", "code", "#83DCCB") { open("CODE LAB") },
            card("ULTRON", "Security, permissions and system monitoring", "shield", "#F0A0B7") { open("SECURITY") }
        ), 9)
        add(row(
            card("FURY", "Missions, planning and automation", "target", "#F1C77C") { open("MISSIONS") },
            card("VISION", "Knowledge, memory and relationships", "brain", "#A9B8FF") { open("MEMORY") }
        ), 9)
        add(card("STRANGE", "Financial intelligence, markets and watchlists",
            "trend", "#D6B5FF") { open("FINANCE") }, 9)
        add(card("MORE SYSTEM TOOLS", "Knowledge graph, sports tracking, skills and the Vortex remain available here.",
            "spark", "#8FE9FF") { open("GRAPH") }, 10)
        add(row(
            card("Knowledge Graph", "Explore linked information", "trend") { open("GRAPH") },
            card("Sports", "Matches and scorecards", "trend") { open("SPORTS") }
        ), 9)
        add(row(
            card("Skills", "Installed capabilities", "spark") { open("SKILLS") },
            card("Vortex", "Background automation", "swirl") { open("VORTEX") }
        ), 9)
    }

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
            else -> "Want to check today's matches?" to { open("SPORTS") }
        }
        add(card("Idea for you", idea.first + "\nTap to say yes.", "spark", HudDesign.PURPLE, click = idea.second), 9)
        add(row(pill("Sports", "trend", "#4FE3A8") { open("SPORTS") },
            pill("Chat", "chat", "#B58AFF") { open("CHAT") }), 10, 14)
        chips("Check again" to { boot() }, "All skills" to { open("SKILLS") },
            "Find improvements" to { command("find improvements") })
    }

    // ---------- startup ----------

    private fun speak(words: String, done: () -> Unit = {}) {
        // While a voice conversation is running, the voice service does the talking
        if (WakeWordService.conversing) return done()
        val clean = words.substringBefore('\u0002').substringBefore("\n\nSource").take(20000)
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
        subtitle.text = "SPORTS • TAP A MATCH FOR ITS SCORECARD"
        chips(*Feeds.SPORTS.keys.map { name ->
            (if (name == sport) "■ $name" else name) to { sport = name; feedFailed = ""; render() }
        }.toTypedArray(), bracket = false, top = 4)
        val chosen = sport
        val list = feed(chosen, matches, 30_000L) { Feeds.matches(chosen) }
        if (list == null) { waiting(chosen); return }
        val at = matches[chosen]?.first ?: System.currentTimeMillis()
        add(text("Updated " + java.text.SimpleDateFormat("h:mm:ss a", java.util.Locale.US).format(java.util.Date(at)),
            11f, "#8FA6BA"), 8)
        if (list.isEmpty()) add(card("No matches", "Nothing listed for $chosen right now.", "clock"), 10)
        list.forEach { game ->
            val live = game.state.startsWith("LIVE")
            add(card(game.title, listOf(game.score, game.state, game.league.takeIf { it != chosen }.orEmpty())
                .filter { it.isNotBlank() }.joinToString("\n"), if (live) "bolt" else "trend",
                if (live) HudDesign.GREEN else HudDesign.CYAN, border = if (live) "#2B7A5A" else "#27445A") {
                scorecard(game)
            }, 9)
        }
        chips("Refresh" to { matches.remove(chosen); feedFailed = ""; render() },
            "Sports news" to { command("latest $chosen news today") })
    }

    /** Full-screen match centre. Live games refresh automatically. */
    private fun scorecard(game: Feeds.Match) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(argb("#091725"), argb("#060D18"))
            )
            setPadding(u(15), u(12), u(15), u(12))
        }

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("MATCH CENTRE", 11f, "#6CDCF8", true),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("✕", 22f, "#D4E5F1").apply {
                gravity = Gravity.CENTER
                setPadding(u(12), u(6), u(8), u(6))
                setOnClickListener { dialog.dismiss() }
            })
        }
        root.addView(header)

        root.addView(text(game.title, 19f, "#E9F6FF", true).apply {
            setPadding(u(2), u(15), u(2), u(8))
        })

        val status = text(
            game.state.ifBlank { "MATCH DETAILS" }.uppercase(),
            10.5f, if (game.state.startsWith("LIVE")) "#5CE5A5" else "#91AFC4", true
        ).apply {
            background = shape("#102A3C", "#28536D", 8)
            setPadding(u(11), u(8), u(11), u(8))
        }
        root.addView(status)

        val scoreHero = column(
            text("CURRENT SCORE", 9.5f, "#82A6BC", true),
            text(game.score.ifBlank { "Score not published yet" }, 17f, "#F0FAFF", true)
        ).apply {
            background = glowing("#10263A", "#287CA0", 14)
            setPadding(u(16), u(15), u(16), u(15))
        }
        root.addView(scoreHero, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = u(12)
            bottomMargin = u(12)
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, u(4), 0, u(16))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        lateinit var loadScorecard: () -> Unit
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("REFRESH", 11f, "#83E4FF", true).apply {
                gravity = Gravity.CENTER
                background = shape("#102C40", "#32728E", 9)
                setPadding(u(15), u(12), u(15), u(12))
                setOnClickListener { loadScorecard() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("OPEN ESPN ↗", 11f, "#83E4FF", true).apply {
                gravity = Gravity.CENTER
                background = shape("#102C40", "#32728E", 9)
                setPadding(u(15), u(12), u(15), u(12))
                setOnClickListener {
                    web(game.link.ifEmpty { "https://www.espn.in" })
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = u(8)
            })
        }
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = u(10)
        })

        fun section(name: String, lines: List<String>) {
            if (lines.isEmpty()) return
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = shape("#0D1E2D", "#25435A", 12)
                setPadding(u(13), u(12), u(13), u(12))
            }
            card.addView(text(name, 10.5f, "#63D9F5", true).apply {
                setPadding(0, 0, 0, u(8))
            })
            lines.forEach { line ->
                card.addView(text(line, 12f, "#D0E0EB").apply {
                    typeface = Typeface.create(
                        if (line.length > 26) "sans-serif" else "sans-serif-medium",
                        Typeface.NORMAL
                    )
                    setPadding(0, u(5), 0, u(5))
                    setTextIsSelectable(true)
                })
            }
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = u(9)
            })
        }

        var refreshTask: Runnable? = null

        loadScorecard = {
            content.removeAllViews()
            section("MATCH DATA", listOf("Fetching the latest available scorecard…"))
            Thread {
                val result = runCatching { Feeds.scorecard(game) }
                main.post {
                    if (!dialog.isShowing || isDestroyed) return@post
                    content.removeAllViews()
                    val data = result.getOrElse {
                        "The detailed scorecard is not available right now.\\n" +
                            "${it.message.orEmpty()}\\n\\n${game.score}\\n${game.state}"
                    }
                    val lines = data.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    var heading = "MATCH SUMMARY"
                    var group = mutableListOf<String>()
                    fun flush() {
                        section(heading, group.toList())
                        group.clear()
                    }
                    lines.forEach { line ->
                        val isHeading = line.length in 3..65 &&
                            line == line.uppercase() &&
                            !line.contains(":") &&
                            !line.startsWith("HTTP")
                        if (isHeading) {
                            flush()
                            heading = line
                        } else {
                            group.add(line)
                            if (group.size >= 18) flush()
                        }
                    }
                    flush()
                    if (lines.isEmpty()) section("MATCH DATA", listOf("No scorecard data was returned."))
                    scoreHero.getChildAt(1).let { (it as? TextView)?.text =
                        game.score.ifBlank { "Detailed statistics loaded below" }
                    }
                    status.text = game.state.ifBlank { "MATCH DETAILS" }.uppercase()
                    scroll.post { scroll.scrollTo(0, 0) }

                    if (game.state.startsWith("LIVE")) {
                        refreshTask = Runnable {
                            if (dialog.isShowing) loadScorecard()
                        }
                        main.postDelayed(refreshTask!!, 20000)
                    }
                }
            }.start()
        }

        dialog.setOnDismissListener {
            refreshTask?.let { main.removeCallbacks(it) }
        }
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.apply {
            setLayout(-1, -1)
            statusBarColor = argb("#091725")
            navigationBarColor = argb("#060D18")
        }
        loadScorecard()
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
            voiceLock()
        }, 10)
        add(row(
            card("Voice Selector", "One Fish Audio voice for everything. Tap to change.", "wave") { screen(KeysActivity::class.java) },
            card("Voice Lock Security", if (locked) "On: answers only your voice" else "Off: answers any voice", "voiceid") { voiceLock() }), 12)
        add(row(
            card("Speech-to-Text", "Android speech recognition on this phone", "text") { command("voice log") },
            card("Ambient Audio Ducking", "Lowers other apps while talking", "speaker") { open("SETTINGS") }), 10)
        chips("Interrupt" to { talk(WakeWordService.ACTION_INTERRUPT) }, "Change voice" to { screen(KeysActivity::class.java) },
            "End session" to { talk(WakeWordService.ACTION_STANDBY) },
            "Talk" to { talk(WakeWordService.ACTION_TALK) }, "Voice log" to { command("voice log") })
    }

    private fun chatScreen() {
        subtitle.text = "CHAT • TEXT AND VOICE IN ONE PLACE"
        val lines = Brain.log.takeLast(100)
        if (lines.isEmpty()) add(card("No messages yet", "Type below, or tap the microphone.", "chat"), 10)
        lines.forEach { line ->
            val mine = line.startsWith("YOU: ")
            val full = line.substringBefore('\u0002').removePrefix("YOU: ").removePrefix("JARVIS: ")
            // Sources stay hidden until asked for
            val words = if (mine) full else full.substringBefore("\n\nSource")
            val sources = full.substring(words.length).trim()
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
            if (sources.isNotEmpty()) body.addView(text("Show sources", 11.5f, "#8FE9FF").apply {
                setPadding(u(14), u(6), u(14), u(4))
                setOnClickListener { show("Sources", sources) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(18) })
        }
        if (busy) add(text(Brain.stage.ifEmpty { "JARVIS is working…" }, 12f, "#8FA6BA"), 10)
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
        add(text("", 13.5f, "#C9DCEC").apply {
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
        chips("Search graph" to { open("GRAPH") }, "Import memories" to { addMenu() },
            "Chat history" to { open("CHAT") }, "Audit log" to { show("Audit log", audit()) })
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
                addView(text("$name: [ $value ]", 13.5f), LinearLayout.LayoutParams(0, -2, 1f))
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
        routing.line("Gemini key ${saved("gemini")} • Tavily key", saved("tavily"), null) { Dialogs.keys(this@HudActivity) { render() } }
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
        val wakeThresholds = floatArrayOf(0.30f, 0.40f, 0.50f)
        val wakeOptions = arrayOf(
            "High — more sensitive; TV may trigger it",
            "Balanced",
            "Low — fewer false starts"
        )
        val wakeThreshold = prefs.getFloat("wake_word_threshold", 0.30f)
        val wakeChoice = when {
            wakeThreshold <= 0.35f -> 0
            wakeThreshold <= 0.45f -> 1
            else -> 2
        }
        agents.line("Wake-word sensitivity", wakeOptions[wakeChoice].substringBefore(" —"), null) {
            AlertDialog.Builder(this)
                .setTitle("Wake-word sensitivity")
                .setSingleChoiceItems(wakeOptions, wakeChoice) { dialog, selected ->
                    prefs.edit().putFloat("wake_word_threshold", wakeThresholds[selected]).apply()
                    dialog.dismiss()
                    if (Guardian.running && !WakeWordService.conversing) {
                        talk(WakeWordService.ACTION_STANDBY)
                    }
                    render()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        agents.line("High-Risk Actions", "ALWAYS ASK", null) { open("SECURITY") }
        add(agents, 10)

        val system = section("System Automation & Background Service")
        system.flag("Quiet Mode", "quiet", false)
        system.flag("Offline Mode", "offline", false)
        system.line("Kokoro offline voice", KokoroModelInstaller.status(this), null) {
            if (KokoroModelInstaller.downloading) {
                show("Download in progress", "The offline voice download is already running.")
            } else if (KokoroModelInstaller.isInstalled(this)) {
                show(
                    "Kokoro offline voice",
                    "Kokoro is ready for English. Hindi and Hinglish continue using the phone voice."
                )
            } else {
                promptKokoroDownload()
            }
        }
        if (KokoroModelInstaller.isInstalled(this)) {
            system.flag("Use Kokoro for English", "kokoro_voice_enabled", true)
        }
        add(system, 10)

        val test = column(text("DIAGNOSTIC TEST: [ RUN SYSTEM CHECK ]", 13f, HudDesign.GREEN, true),
            text("Mic • Wake word • Web search • SEC feed • Voice • Memory", 10.5f, "#8FA6BA").apply { setPadding(0, u(7), 0, 0) })
        test.background = shape("#0F2224", "#2B6A58")
        test.setPadding(u(13), u(12), u(13), u(12))
        test.setOnClickListener { command("run diagnostics") }
        add(test, 10)
        add(row(card("Voice lock", if (SpeakerId.enabled(this)) "On" else "Off", "voiceid") { voiceLock() },
            card("Phone permissions", "Background and alerts", "shield") { Dialogs.permissions(this) }), 10)
        add(row(card("Backup memories", "Save to Downloads", "note") { Dialogs.backup(this) },
            card("Activity", "Which model answered", "clock") {
                show("Activity", Brain.activity(this).joinToString("\n\n"))
            }), 10)
        val online = Brain.prefs(this).getBoolean("cloud_hearing", true)
        chips((if (online) "Online hearing: on" else "Online hearing: off") to {
            Brain.prefs(this).edit().putBoolean("cloud_hearing", !online).apply(); render()
        })
        chips("Background check" to { command("background check") }, "Voice log" to { command("voice log") },
            "Clear chat" to { command("clear chat") })
    }

    private fun promptKokoroDownload() {
        val confirm = AlertDialog.Builder(this)
            .setTitle("Download offline English voice?")
            .setMessage(
                "This downloads about 147 MB and needs around 350 MB of free space temporarily. " +
                    "Use Wi-Fi if available; mobile data may be used. Keep JARVIS open. " +
                    "Kokoro speaks English; Hindi and Hinglish keep using the phone voice."
            )
            .setNegativeButton("Not now", null)
            .setPositiveButton("Download", null)
            .create()
        confirm.setOnShowListener {
            confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                confirm.dismiss()
                downloadKokoroModel()
            }
        }
        confirm.show()
    }

    private fun downloadKokoroModel() {
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        val status = text("Preparing download…", 12.5f, "#D5E2EE")
        val content = column(status, progress).apply {
            setPadding(u(18), u(12), u(18), u(12))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Installing offline voice")
            .setView(content)
            .setNegativeButton("Cancel") { _, _ -> KokoroModelInstaller.cancelDownload() }
            .create()
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()

        KokoroModelInstaller.download(
            this,
            onProgress = { percent ->
                if (!isFinishing) {
                    progress.progress = percent
                    status.text = "Downloaded $percent% • keep JARVIS open"
                }
            },
            onComplete = { error ->
                if (dialog.isShowing) dialog.dismiss()
                if (tab == "SETTINGS" && !isFinishing) render()
                if (error != null && error != "Download cancelled" && !isFinishing) {
                    show("Voice download failed", "$error\n\nJARVIS will keep using the phone voice.")
                }
            }
        )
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
        subtitle.text = "SKILLS"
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
