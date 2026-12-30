package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale

/** The J.A.R.V.I.S. interface: Home, Agents, Talk, Finance, System and Vision. */
class HudActivity : Activity() {

    companion object {
        var visible = false
        private var report: Startup.Report? = null
        private var greeting = ""
        private var bootedAt = 0L
        private var latency = 0L
        private var sport = "Cricket"
        private var chartDays = 7
        private val matches = HashMap<String, kotlin.Pair<Long, List<Feeds.Match>>>()
        private val charts = HashMap<String, kotlin.Pair<Long, List<Float>>>()
        private val coins = HashMap<String, kotlin.Pair<Long, List<String>>>()
        private val stocks = HashMap<String, kotlin.Pair<Long, List<String>>>()
        private var insight = ""
        private var seen = ""
    }

    private lateinit var root: FrameLayout
    private var checking = false
    private val loading = HashSet<String>()
    private val failures = HashMap<String, String>()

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
                    open("TALK")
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
                    open("TALK")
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


    /** Things asked for by voice, the widget, the plus button or a card. */
    private fun perform(action: String) {
        when (action) {
            "@file" -> pick(3, documents())
            "@camera" -> { describeNext = true; if (cameraAllowed()) takePhoto() }
            "@folder" -> pick(5, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
            "@model" -> pick(6, documents())
            "@memories" -> pick(2, documents())
            "@settings" -> Dialogs.keys(this) { render() }
            "@talk" -> talk(WakeWordService.ACTION_TALK)
            "@vortex" -> open("SETTINGS")
            "@hud" -> open("HOME")
            "@missions" -> screen(MissionsActivity::class.java)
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
            open("TALK")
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
    private lateinit var subtitle: TextView
    private lateinit var headerSide: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var talkBar: LinearLayout
    private lateinit var capture: EditText
    private var hero: OrbImage? = null
    private var wave: SoundWave? = null
    private var feed: CameraFeed? = null
    private var shown = ""
    private var busy = false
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
            if (changed && tab == "TALK") render()
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (signature() != shown && !capture.hasFocus()) render()
            main.postDelayed(this, 2500)
        }
    }

    private fun signature() = "$tab $busy ${Missions.all(this)} ${Brain.log.size} ${Team.pending(this)} " +
        "${Autopilot.on(this)} ${Brain.prefs(this).getString("reminders", "")}"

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
        if (tab == "VISION") feed?.start()
        main.post(refresh)
        // A fresh system check and greeting on opening, and again after ten minutes away
        if (!checking && (report == null || SystemClock.elapsedRealtime() - bootedAt > 600_000)) boot()
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null
        feed?.stop()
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

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (tab == "HOME") super.onBackPressed() else open("HOME")
    }

    /** Older screen names still arrive from voice commands and notifications. */
    private fun open(name: String) {
        val next = when (name) {
            "CHAT", "VOICE", "COMMUNICATION", "SEARCH", "CODE LAB" -> "TALK"
            "FINANCIAL" -> "FINANCE"
            "SECURITY", "VORTEX" -> "SETTINGS"
            "MISSIONS" -> return screen(MissionsActivity::class.java)
            "GRAPH" -> return screen(GraphActivity::class.java)
            "HOME", "AGENTS", "TALK", "FINANCE", "SYSTEM", "VISION", "SETTINGS", "SPORTS" -> name
            else -> "AGENTS"
        }
        if (next != "VISION") { feed?.stop(); feed = null }
        failures.clear()
        tab = next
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
        if (tab != "TALK" && action == WakeWordService.ACTION_TALK) open("TALK")
    }

    private fun cameraAllowed(): Boolean {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return true
        requestPermissions(arrayOf(Manifest.permission.CAMERA), 2)
        return false
    }

    /** Sends a command to the brain. The reply shows in the chat. */
    private fun command(words: String, work: () -> String = { Brain.reply(applicationContext, words) }) {
        if (busy) return
        busy = true
        if (WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
        Providers.stop()
        render()
        Thread {
            val began = SystemClock.elapsedRealtime()
            val answer = try { work() } catch (e: Exception) { "Something went wrong: ${e.message}" }
            main.post {
                busy = false
                latency = SystemClock.elapsedRealtime() - began
                if (!isDestroyed) {
                    render()
                    speak(answer)
                }
            }
        }.start()
    }

    private fun ask(words: String) {
        open("TALK")
        command(words)
    }

    private fun submit() {
        val words = input.text.toString().trim()
        val selectedFiles = attachments.toList()
        if (words.isEmpty() && selectedFiles.isEmpty()) return
        if (busy) return
        input.setText("")
        if (selectedFiles.isEmpty()) return command(words)
        attach(null)
        val question = words.ifEmpty { "Analyse the attached files and explain the important information." }
        command(question) {
            if (selectedFiles.size == 1) Brain.reply(applicationContext, question, selectedFiles.first())
            else Brain.replyFiles(applicationContext, question, selectedFiles)
        }
    }

    // ---------- sizes, text and cards, measured on the design images ----------

    private val contentWidth by lazy {
        val screen = resources.displayMetrics
        minOf(screen.widthPixels, screen.heightPixels, (600 * screen.density).toInt())
    }
    private val k by lazy { contentWidth / 490f }
    private fun u(v: Number) = (v.toFloat() * k).toInt()
    private fun argb(value: String) = Ui.color(value)

    private fun text(value: String, size: Float = 14f, color: String = Ui.TEXT, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k)
            setTextColor(argb(color))
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun shape(fill: String, border: String, radius: Number = 12, width: Float = 1.2f) =
        GradientDrawable().apply {
            setColor(argb(fill))
            cornerRadius = u(radius).toFloat()
            setStroke(maxOf(1, u(width)), argb(border))
        }

    private fun glowing(fill: String, accent: String, radius: Number = 12) = LayerDrawable(arrayOf(shape(fill, accent, radius)))

    private fun row(vararg views: View, gap: Int = 12) = LinearLayout(this).apply {
        views.forEachIndexed { i, view ->
            addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) marginStart = u(gap) })
        }
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun add(view: View, top: Number = 12, side: Number = 20, height: Int = -2) =
        body.addView(view, LinearLayout.LayoutParams(-1, height).apply {
            topMargin = u(top); marginStart = u(side); marginEnd = u(side)
        })

    private fun panel(title: String = "") = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(Ui.CARD, Ui.EDGE, 14)
        setPadding(u(15), u(14), u(15), u(15))
        if (title.isNotEmpty()) addView(text(title, 16f, Ui.TEXT, true).apply { setPadding(0, 0, 0, u(10)) })
    }

    private fun button(label: String, color: String = Ui.TEXT, fill: String = "#1B2A3C", click: () -> Unit) =
        text(label, 13f, color).apply {
            gravity = Gravity.CENTER
            background = shape(fill, if (color == Ui.TEXT) "#3A4F66" else color, 8)
            setPadding(u(12), u(8), u(12), u(8))
            setSingleLine(true)
            setOnClickListener { click() }
        }

    private fun buttons(vararg items: View) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            items.forEachIndexed { i, item ->
                addView(item, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = u(9) })
            }
        })
    }

    @Suppress("UNUSED_PARAMETER")
    private fun card(title: String, value: String, mark: String = "", accent: String = Ui.CYAN, click: (() -> Unit)? = null) =
        panel().apply {
            addView(text(title, 15f, if (accent == Ui.CYAN) Ui.TEXT else accent, true))
            addView(text(value, 13f, Ui.MUTED).apply { setPadding(0, u(6), 0, 0) })
            if (click != null) setOnClickListener { click() }
        }

    private fun chips(vararg items: kotlin.Pair<String, () -> Unit>, bracket: Boolean = false, top: Number = 12) {
        add(buttons(*items.map { (name, click) -> button(if (bracket) "[ $name ]" else name) { click() } }.toTypedArray()), top)
    }

    private fun field(hintText: String) = EditText(this).apply {
        hint = hintText
        setSingleLine(true)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * k)
        setTextColor(argb(Ui.TEXT))
        setHintTextColor(argb(Ui.MUTED))
        background = null
        setPadding(0, 0, 0, 0)
    }

    private fun icon(name: String, on: Boolean, size: Number, click: (() -> Unit)? = null) = TabIcon(this, name, on).apply {
        contentDescription = name
        if (click != null) setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(u(size), u(size))
    }

    private fun orb(art: Int, height: Int, rings: Boolean = true, top: Number = 0) =
        OrbImage(this, art, rings).also {
            hero = it
            add(it, top, 0, u(height))
        }

    private fun picture(art: Int) = ImageView(this).apply { setImageResource(art) }

    private fun heading(title: String, note: String) {
        add(text(title, 25f, Ui.TEXT, true), 16)
        add(text(note, 13.5f, Ui.MUTED), 4)
    }

    private fun badge(words: String, color: String) = add(FrameLayout(this).apply {
        addView(text(words, 11.5f, color, true).apply {
            background = shape("#122A2E", color, 20)
            setPadding(u(14), u(6), u(14), u(6))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL))
    }, 6)

    private fun show(title: String, value: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(value.ifEmpty { "Nothing yet." })
            .setPositiveButton("Close", null).show()
    }

    private fun audit() = Missions.all(this).takeLast(5).joinToString("\n\n") { task ->
        val log = task.optJSONArray("log") ?: JSONArray()
        task.optString("goal") + "\n" + (0 until log.length()).joinToString("\n") { log.getString(it) }
    } + "\n\n" + Autopilot.events(this).takeLast(15).joinToString("\n")

    private fun fill(start: String) {
        open("TALK")
        input.setText(start)
        input.setSelection(start.length)
        input.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input, 0)
    }

    private fun voiceLock() = Dialogs.voiceLock(this, { talk(WakeWordService.ACTION_STOP) }, { standby() })

    // ---------- frame: header, bars and tabs ----------

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Brain.load(this)
        tab = state?.getString("tab") ?: "HOME"
        window.statusBarColor = argb(Ui.BG)
        window.navigationBarColor = argb("#0E1826")

        subtitle = text("", 10.5f, Ui.MUTED).apply { setSingleLine(true); ellipsize = TextUtils.TruncateAt.END }
        headerSide = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = text("J.A.R.V.I.S.", 24f, Ui.TEXT).apply {
            typeface = resources.getFont(R.font.orbitron)
            setSingleLine(true)
        }
        val dot = View(this).apply { background = shape(Ui.CYAN, Ui.CYAN, 6) }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(20), u(10), u(14), u(8))
            addView(column(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title)
                addView(dot, LinearLayout.LayoutParams(u(9), u(9)).apply { marginStart = u(9) })
            }, subtitle), LinearLayout.LayoutParams(0, -2, 1f))
            addView(headerSide)
            addView(FrameLayout(context).apply {
                background = shape(Ui.CARD, Ui.EDGE, 20)
                addView(TabIcon(context, "gear", false), FrameLayout.LayoutParams(u(22), u(22), Gravity.CENTER))
                contentDescription = "Settings"
                setOnClickListener { open("SETTINGS") }
            }, LinearLayout.LayoutParams(u(38), u(38)).apply { marginStart = u(8) })
        }
        body = column().apply { setPadding(0, 0, 0, u(20)); clipChildren = false }
        scroll = ScrollView(this).apply {
            addView(body)
            isVerticalScrollBarEnabled = false
            isFillViewport = true
        }

        input = field("Message JARVIS…").apply {
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> submit(); true }
        }
        capture = field("Quick capture: An idea, a follow-up…").apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> saveCapture(); true }
        }
        fileChip = text("", 12.5f, Ui.CYAN).apply {
            visibility = View.GONE
            setPadding(u(20), u(4), u(20), u(4))
            setOnClickListener { attach(null) }
        }
        val messageRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(Ui.CARD, "#3A5570", 10)
            setPadding(u(12), u(11), u(12), u(11))
            addView(icon("clip", false, 24) { addMenu() })
            addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(10); marginEnd = u(10) })
            addView(icon("send", false, 24) { submit() })
        }
        val mic = FrameLayout(this).apply {
            background = shape("#123246", Ui.CYAN, 34, 2f)
            addView(TabIcon(context, "mic", true), FrameLayout.LayoutParams(u(34), u(34), Gravity.CENTER))
            contentDescription = "Talk"
            setOnClickListener { talk(WakeWordService.ACTION_TALK) }
        }
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(button("End Session", Ui.RED, "#2A1620") { talk(WakeWordService.ACTION_STANDBY) })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(mic, LinearLayout.LayoutParams(u(66), u(66)))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(button("Interrupt", Ui.AMBER, "#2A2216") {
                Providers.stop()
                talk(WakeWordService.ACTION_INTERRUPT)
            })
        }
        talkBar = column(fileChip, messageRow, controls).apply {
            setPadding(u(20), u(8), u(20), u(8))
        }
        tabs = LinearLayout(this).apply { setBackgroundColor(argb("#0E1826")) }

        val screenView = column(header, View(this).apply { setBackgroundColor(argb("#1D3044")) }).apply {
            getChildAt(1).layoutParams = LinearLayout.LayoutParams(-1, maxOf(1, u(1)))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(talkBar, LinearLayout.LayoutParams(-1, -2))
            addView(tabs, LinearLayout.LayoutParams(-1, -2))
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(argb(Ui.BG))
            addView(screenView, FrameLayout.LayoutParams(
                if (resources.displayMetrics.widthPixels > contentWidth) contentWidth else -1, -1, Gravity.CENTER_HORIZONTAL))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val space = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.ime() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(space.left, space.top, space.right, space.bottom)
                android.view.WindowInsets.CONSUMED
            }
        } else root.fitsSystemWindows = true
        // No text box grabs the keyboard when a screen opens
        root.isFocusableInTouchMode = true
        setContentView(root)
        root.requestFocus()
        photo = state?.getString("photo")?.let { android.net.Uri.parse(it) }
        render()
        Dialogs.crash(this)
        if (state == null) receive(intent)
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        val selected = if (tab in listOf("HOME", "AGENTS", "TALK", "FINANCE", "SYSTEM")) tab
            else if (tab == "VISION") "AGENTS" else if (tab == "SETTINGS") "SYSTEM" else "HOME"
        listOf("HOME" to "Home", "AGENTS" to "Agents", "TALK" to "Talk", "FINANCE" to "Finance", "SYSTEM" to "System")
            .forEach { (name, label) ->
                val on = name == selected
                tabs.addView(column(
                    View(this).apply { setBackgroundColor(argb(if (on) Ui.CYAN else "#00000000")) },
                    TabIcon(this, name, on),
                    text(label, 12f, if (on) Ui.CYAN else Ui.MUTED).apply { gravity = Gravity.CENTER }
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    if (on) setBackgroundColor(argb("#17283A"))
                    getChildAt(0).layoutParams = LinearLayout.LayoutParams(-1, u(3))
                    getChildAt(1).layoutParams = LinearLayout.LayoutParams(u(30), u(30)).apply { topMargin = u(10) }
                    getChildAt(2).layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(4); bottomMargin = u(9) }
                    contentDescription = label
                    setOnClickListener { open(name) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
    }

    private fun pills(vararg items: kotlin.Pair<String, String>) {
        headerSide.removeAllViews()
        if (items.isEmpty()) return
        val box = LinearLayout(this).apply {
            background = shape(Ui.CARD, Ui.EDGE, 8)
            setPadding(u(4), u(5), u(4), u(5))
            items.forEach { (name, value) ->
                addView(column(text(name, 9f, Ui.MUTED).apply { gravity = Gravity.CENTER },
                    text(value, 11f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }).apply {
                    setPadding(u(7), 0, u(7), 0)
                })
            }
        }
        headerSide.addView(box)
    }

    private fun usedMemory(): Triple<Int, Long, Long> {
        val info = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val used = info.totalMem - info.availMem
        return Triple((used * 100 / info.totalMem).toInt(), used, info.totalMem)
    }

    private fun gb(bytes: Long) = String.format(Locale.US, "%.1f", bytes / 1_073_741_824.0)

    private fun hearing() = if (Brain.prefs(this).getBoolean("cloud_hearing", true) && !Offline.active(this)) "ONLINE" else "LOCAL"

    private fun speed() = if (latency == 0L) "—" else if (latency < 1000) "${latency}ms"
        else String.format(Locale.US, "%.1fs", latency / 1000.0)

    private fun render() {
        shown = signature()
        val y = scroll.scrollY
        (capture.parent as? ViewGroup)?.removeView(capture)
        (feed?.parent as? ViewGroup)?.removeView(feed)
        body.removeAllViews()
        hero = null
        wave = null
        talkBar.visibility = if (tab == "TALK") View.VISIBLE else View.GONE
        val online = if (Offline.active(this)) "OFFLINE" else "ONLINE"
        subtitle.text = when (tab) {
            "HOME" -> "SYSTEM $online • HYBRID CORE"
            "AGENTS" -> "SYSTEM $online • 6 SPECIALISTS"
            "TALK" -> "TALK • FRIDAY ACTIVE • ${voiceState.uppercase()}"
            "FINANCE" -> "FINANCE • STRANGE • MARKETS"
            "SYSTEM" -> "SYSTEM • DIAGNOSTICS & TELEMETRY"
            "VISION" -> "VISION • CAMERA & OBJECT RECOGNITION"
            "SPORTS" -> "SPORTS • LIVE SCORES"
            else -> "SETTINGS"
        }
        when (tab) {
            "HOME" -> pills("LATENCY" to speed(), "MEMORY" to "${usedMemory().first}%", "HEARING" to hearing())
            "TALK", "FINANCE" -> pills("HEARING" to hearing(), "LATENCY" to speed())
            "SYSTEM" -> pills("VOICE" to if (Offline.active(this)) "PHONE" else "ONLINE")
            else -> pills()
        }
        drawTabs()
        when (tab) {
            "HOME" -> home()
            "AGENTS" -> agents()
            "TALK" -> conversation()
            "FINANCE" -> finance()
            "SYSTEM" -> system()
            "VISION" -> vision()
            "SPORTS" -> sportsScreen()
            else -> settingsScreen()
        }
        if (tab != "TALK") scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------- requests that need your answer ----------

    private fun decision(title: String, words: String, detail: String, yes: String, approve: () -> Unit, reject: () -> Unit) {
        val box = panel()
        box.background = shape("#231C14", Ui.AMBER, 14)
        box.addView(text(title, 14f, Ui.AMBER, true))
        box.addView(text(words, 13.5f).apply { setPadding(0, u(7), 0, u(4)) })
        if (detail.isNotEmpty()) box.addView(text(detail, 12f, Ui.MUTED))
        box.addView(buttons(button(yes, Ui.CYAN) { approve(); render() }, button("Deny", Ui.RED, "#2A1620") { reject(); render() })
            .apply { setPadding(0, u(10), 0, 0) })
        add(box)
    }

    private fun waitingForYou() {
        Team.pending(this).lastOrNull()?.let { idea ->
            val id = idea.optLong("id")
            decision("NEW IDEA", Team.describe(idea), "", "Approve",
                { show("Team", Team.decide(this, id, true)) }, { show("Team", Team.decide(this, id, false)) })
        }
        Missions.needingPermission(this)?.let { task ->
            val id = task.getLong("id")
            val ticket = Missions.ticket(task)
            decision("PERMISSION REQUIRED • MISSION", task.optString("goal"), Missions.plan(task), "Allow",
                { Missions.allow(this, id, ticket) }, { Missions.deny(this, id) })
        }
        Missions.all(this).firstOrNull { it.optString("status") == "WAITING_FOR_APPROVAL" }?.let { task ->
            val box = card("APPROVAL REQUEST", task.optString("goal").take(140) + "\nTap to review before sharing.",
                accent = Ui.AMBER) { screen(MissionsActivity::class.java) }
            add(box)
        }
    }

    // ---------- home ----------

    private fun userName(): String = runCatching {
        Memory.get(this).all().firstNotNullOfOrNull {
            Regex("\\bmy name is ([A-Za-z]{2,20})", RegexOption.IGNORE_CASE).find(it.second)?.groupValues?.get(1)
        }.orEmpty()
    }.getOrDefault("")

    private fun saveCapture() {
        val words = capture.text.toString().trim()
        if (words.isEmpty() || busy) return
        capture.setText("")
        capture.clearFocus()
        ask("remember $words")
    }

    private fun sameDay(time: Long): Boolean {
        val a = Calendar.getInstance()
        val b = Calendar.getInstance().apply { timeInMillis = time }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun home() {
        orb(R.drawable.orb_home, 320)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (hour) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; else -> "evening" }
        val name = userName().replaceFirstChar { it.uppercase() }
        add(text("Good $part${if (name.isEmpty()) "" else ", $name"}.", 28f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }, 0)
        val problems = report?.problems?.size
        add(text("Ready when you are. " + when (problems) {
            null -> "Checking systems…"
            0 -> "System fully synchronized."
            else -> "$problems item(s) need attention."
        }, 15.5f, Ui.MUTED).apply { gravity = Gravity.CENTER }, 4)

        val missions = Missions.all(this)
        val decisions = Team.pending(this).size + missions.count { it.optString("status") in listOf(Missions.ASK, "WAITING_FOR_APPROVAL") }
        val summary = panel()
        summary.addView(text(if (decisions == 0) "No decisions waiting." else "$decisions decision(s) waiting for you.", 14.5f, Ui.TEXT, true))
        summary.addView(buttons(button("Daily brief") { ask("brief me") }, button("Plan tomorrow") { fill("plan tomorrow: ") })
            .apply { setPadding(0, u(9), 0, 0) })
        add(summary, 18)
        waitingForYou()

        val items = mutableListOf<Triple<String, String, Boolean>>()
        val reminders = runCatching { JSONArray(Brain.prefs(this).getString("reminders", "[]")) }.getOrDefault(JSONArray())
        val clock = java.text.SimpleDateFormat("h:mm a", Locale.US)
        for (i in 0 until reminders.length()) {
            val item = reminders.getJSONObject(i)
            val time = item.optLong("time")
            if (sameDay(time)) items.add(Triple(item.optString("text"), clock.format(time), false))
        }
        missions.filter { sameDay(it.optLong("id")) && it.optString("status") != "CANCELLED" }.forEach {
            items.add(Triple(it.optString("goal"), "Mission", it.optString("status") == "COMPLETED"))
        }
        val today = panel("Today — ${items.count { it.third }} of ${items.size} done")
        if (items.isEmpty()) today.addView(text("Nothing planned yet.", 13f, Ui.MUTED))
        items.sortedByDescending { it.third }.take(3).forEach { (words, note, done) ->
            today.addView(text("${if (done) "✓" else "◉"}  $words", 13.5f, if (done) Ui.MUTED else Ui.TEXT).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, u(5), 0, 0)
            })
            if (!done) today.addView(text("     — $note", 11.5f, Ui.MUTED))
        }
        today.setOnClickListener { ask("show reminders") }

        val network = panel("Agents Network — 6 active")
        val strip = LinearLayout(this)
        listOf("FRIDAY" to R.drawable.orb_friday, "XAVIER" to R.drawable.orb_xavier, "ROCKET" to R.drawable.orb_rocket,
            "VISION" to R.drawable.orb_vision, "STRANGE" to R.drawable.orb_strange, "KAREN" to R.drawable.orb_karen)
            .forEach { (agent, art) ->
                strip.addView(column(picture(art), text(agent, 10.5f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }).apply {
                    getChildAt(0).layoutParams = LinearLayout.LayoutParams(u(50), u(50)).apply { gravity = Gravity.CENTER }
                    setOnClickListener { agentSheet(agent) }
                }, LinearLayout.LayoutParams(u(62), -2))
            }
        network.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(strip) })
        network.addView(button("Explore 6 Specialists →", "#B7A7FF", "#1D1C36") { open("AGENTS") },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(10) })
        add(row(today, network))

        val routine = panel("Automation & Daily Routine")
        fun gauge(label: String, value: String, part: Float, tint: String) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ring(context, part, tint), LinearLayout.LayoutParams(u(42), u(42)))
            addView(column(text(label, 12f, Ui.MUTED), text(value, 17f, Ui.TEXT, true)),
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(9) })
        }
        val battery = Autopilot.battery(this)
        val free = Autopilot.freeGb(this)
        val memory = usedMemory().first
        routine.addView(row(gauge("Battery", "$battery%", battery / 100f, "#5B9BF0"),
            gauge("Free", "$free GB", free / 256f, Ui.GREEN), gauge("RAM", "$memory%", memory / 100f, "#F08A5B")))
        routine.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape("#1A2839", "#35495F", 10)
            setPadding(u(13), u(11), u(11), u(11))
            addView(capture, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon("mic", true, 24) { talk(WakeWordService.ACTION_TALK) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(14) })
        add(routine)
    }

    // ---------- agents ----------

    private fun agents() {
        heading("Agents Network", "Specialists rotating around J.A.R.V.I.S. central core")
        add(OrbitView(this, if (busy) "XAVIER" else if (voiceState != WakeWordService.STATE_STANDBY) "FRIDAY" else "") {
            agentSheet(it)
        }, 14, 6)
    }

    private fun sheet(title: String, vararg items: kotlin.Pair<String, () -> Unit>) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }

    private fun agentSheet(name: String) {
        when (name) {
            "FRIDAY" -> sheet("FRIDAY • Voice & Comm",
                "Talk now" to { talk(WakeWordService.ACTION_TALK) },
                "Voice and API keys" to { screen(KeysActivity::class.java) },
                "Voice lock" to { voiceLock() },
                "Voice log" to { ask("voice log") })
            "XAVIER" -> sheet("XAVIER • Research & Search",
                "Search the web" to { fill("search ") },
                "Check a claim" to { fill("fact check ") },
                "Sports scores" to { open("SPORTS") })
            "ROCKET" -> sheet("ROCKET • Coding & Engineering",
                "Write code" to { fill("write code for ") },
                "Learn a new skill" to { fill("learn a skill that ") },
                "Self test" to { ask("self test") })
            "VISION" -> sheet("VISION • Knowledge & Memory",
                "Camera vision" to { open("VISION") },
                "Saved memories" to { memories() },
                "Knowledge graph" to { screen(GraphActivity::class.java) },
                "Ask my library" to { fill("ask library ") })
            "STRANGE" -> sheet("STRANGE • Financial Intelligence",
                "Finance screen" to { open("FINANCE") },
                "Research desk" to { screen(FinanceActivity::class.java) },
                "My budget" to { ask("my budget") })
            "KAREN" -> sheet("KAREN • Data & Assist",
                "Missions" to { screen(MissionsActivity::class.java) },
                "Show reminders" to { ask("show reminders") },
                "Attach files" to { open("TALK"); addMenu() })
            else -> sheet("J.A.R.V.I.S.",
                "Daily brief" to { ask("brief me") },
                "Run diagnostics" to { ask("run diagnostics") },
                "Audit log" to { show("Audit log", audit()) })
        }
    }

    private fun memories() {
        val saved = Memory.get(this).all()
        show("Saved memories (${saved.size})", saved.take(50).joinToString("\n\n") { it.second })
    }

    // ---------- talk ----------

    private fun conversation() {
        orb(R.drawable.orb_talk, 250)
        add(text(if (busy) "THINKING…" else if (voiceState == WakeWordService.STATE_STANDBY) "SAY “HEY JARVIS”"
            else "${voiceState.uppercase()} • FRIDAY", 13f, Ui.CYAN, true).apply { gravity = Gravity.CENTER }, 2)
        val line = SoundWave(this)
        wave = line
        add(line, 6, 0, u(48))
        hero?.busy = busy
        add(text(if (busy) Brain.stage.ifEmpty { "Working on it…" } else voiceText.take(300), 14f, Ui.MUTED)
            .apply { gravity = Gravity.CENTER }, 6)
        waitingForYou()

        val lines = Brain.log.takeLast(30)
        lines.forEach { entry ->
            val mine = entry.startsWith("YOU: ")
            val full = entry.substringBefore('\u0002').removePrefix("YOU: ").removePrefix("JARVIS: ")
            val words = if (mine) full else full.substringBefore("\n\nSource")
            val sources = full.substring(words.length).trim()
            val bubble = column().apply {
                background = shape(if (mine) "#272C4A" else "#132B3E", if (mine) "#454E80" else "#2E5873", 14)
                setPadding(u(14), u(11), u(14), u(12))
                if (!mine) addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(picture(R.drawable.orb_friday), LinearLayout.LayoutParams(u(26), u(26)))
                    addView(text("J.A.R.V.I.S. (${Brain.agentOf(entry)})", 13f, Ui.TEXT, true),
                        LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(8) })
                })
                addView(text(words, 14f).apply { setTextIsSelectable(true) })
                if (sources.isNotEmpty()) addView(text("Show sources", 12f, Ui.CYAN).apply {
                    setPadding(0, u(8), 0, 0)
                    setOnClickListener { show("Sources", sources) }
                })
            }
            body.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = if (mine) Gravity.END else Gravity.START
                topMargin = u(10)
                marginStart = u(if (mine) 80 else 20)
                marginEnd = u(if (mine) 20 else 50)
            })
        }
        if (lines.isNotEmpty()) scroll.post { if (!input.hasFocus()) scroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------- finance ----------

    private fun get(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            check(connection.responseCode == 200) { "Market data is busy. Try again in a minute." }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun finance() {
        heading("Financial Intelligence", "Managed by Specialist STRANGE • Markets and watchlist")
        val prices = feed("coins", coins, 120_000) {
            val json = JSONObject(get("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum" +
                "&vs_currencies=usd&include_24hr_change=true"))
            listOf("BTC" to "bitcoin", "ETH" to "ethereum").map { (short, id) ->
                val item = json.getJSONObject(id)
                String.format(Locale.US, "%s: $%,.0f (%+.1f%%)", short, item.getDouble("usd"), item.getDouble("usd_24h_change"))
            }
        }
        val watched = Skills.watched(this).filter { it.optString("kind") == "stocks" }.map { it.optString("name").uppercase() }
        val hero = FrameLayout(this)
        hero.addView(OrbImage(this, R.drawable.orb_finance, false).also { this.hero = it }, FrameLayout.LayoutParams(-1, -1))
        hero.addView(column(
            text("WATCHLIST: ${watched.size} STOCK(S)", 14f, Ui.TEXT, true),
            text(prices?.firstOrNull() ?: "Loading…", 11.5f, Ui.GREEN),
            text("PORTFOLIO: NOT LINKED", 11.5f, Ui.MUTED)
        ).apply { gravity = Gravity.CENTER; for (i in 0 until childCount) (getChildAt(i) as TextView).gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        add(hero, 6, 0, u(260))
        badge("STRANGE CORE: LIVE MARKET FEED", Ui.AMBER)

        val market = panel("Market Trend")
        market.addView(text("BITCOIN • USD • LAST $chartDays DAY(S)", 11.5f, Ui.MUTED))
        val days = chartDays
        val points = feed("chart$days", charts, 300_000) {
            val list = JSONObject(get("https://api.coingecko.com/api/v3/coins/bitcoin/market_chart?vs_currency=usd&days=$days"))
                .getJSONArray("prices")
            val step = maxOf(1, list.length() / 80)
            (0 until list.length() step step).map { list.getJSONArray(it).getDouble(1).toFloat() }
        }
        market.addView(Chart(this, points.orEmpty()), LinearLayout.LayoutParams(-1, u(100)).apply { topMargin = u(8) })
        if (points == null) market.addView(text(failures["chart$days"] ?: "Loading chart…", 12f, Ui.MUTED))
        market.addView(buttons(*(prices.orEmpty().map { button(it) { ask("price of ${it.substringBefore(':')}") } }).toTypedArray())
            .apply { setPadding(0, u(10), 0, 0) })
        market.addView(row(*listOf(1 to "1D", 7 to "1W", 30 to "1M", 90 to "3M", 365 to "1Y").map { (count, label) ->
            text(label, 14f, if (count == chartDays) Ui.CYAN else Ui.MUTED, count == chartDays).apply {
                gravity = Gravity.CENTER
                setPadding(0, u(10), 0, u(4))
                setOnClickListener { chartDays = count; failures.clear(); render() }
            }
        }.toTypedArray(), gap = 4))
        add(market)

        val flow = panel("Resource Flow & Budget")
        val spending = runCatching { Skills.handle(this, "my budget")?.second }.getOrNull()
        flow.addView(text(spending ?: "No spending recorded yet. Say: spent 200 on food.", 13f))
        flow.addView(buttons(button("Add expense") { fill("spent ") }, button("Track stock") { fill("track stock ") })
            .apply { setPadding(0, u(10), 0, 0) })
        add(flow)

        if (watched.isNotEmpty()) {
            val list = panel("Watchlist")
            if (!Vault.has(this, "finnhub")) {
                list.addView(text("Add a Finnhub key to see share prices: ${watched.joinToString()}", 13f, Ui.MUTED))
                list.setOnClickListener { screen(KeysActivity::class.java) }
            } else {
                val quotes = feed("stocks", stocks, 300_000) { watched.take(5).map { Providers.quote(applicationContext, it) } }
                (quotes ?: listOf("Loading…")).forEach { list.addView(text(it, 13f).apply { setPadding(0, u(3), 0, u(3)) }) }
            }
            add(list)
        }

        val advice = panel("STRANGE AI Insights")
        advice.addView(text(insight.ifEmpty { "Ask for a short, sourced summary of today's markets. It is information, not financial advice." }, 13f, Ui.MUTED))
        advice.addView(buttons(button(if (busy) "Working…" else "Get insight") {
            val wanted = watched.joinToString(", ").ifEmpty { "bitcoin and the Indian stock market" }
            command("insight") {
                Brain.reply(applicationContext, "search latest market news for $wanted").also { insight = it.take(900) }
            }
        }, button("Research desk") { screen(FinanceActivity::class.java) }).apply { setPadding(0, u(10), 0, 0) })
        add(advice)
    }

    // ---------- system ----------

    private fun system() {
        heading("Core System Diagnostic", "Hardware, speech engines and the wake word.")
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val heat = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10
        val level = Autopilot.battery(this)
        val (percent, used, total) = usedMemory()
        val core = FrameLayout(this)
        core.addView(OrbImage(this, R.drawable.orb_system, false).also { hero = it }, FrameLayout.LayoutParams(-1, -1))
        fun tag(label: String, value: String, gravity: Int) = core.addView(
            column(text(label, 10.5f, Ui.MUTED), text(value, 14f, Ui.TEXT, true)).apply {
                setPadding(u(16), u(14), u(16), u(14))
            }, FrameLayout.LayoutParams(-2, -2, gravity))
        tag("CPU:", "${Runtime.getRuntime().availableProcessors()} cores", Gravity.TOP or Gravity.START)
        tag("RAM:", "${gb(used)} / ${gb(total)} GB", Gravity.TOP or Gravity.END)
        tag("BATTERY:", "$level%", Gravity.BOTTOM or Gravity.START)
        tag("THERMAL:", "$heat°C ${if (heat < 40) "OK" else "WARM"}", Gravity.BOTTOM or Gravity.END)
        add(core, 6, 6, u(270))
        val problems = report?.problems?.size
        badge(if (problems == null) "CORE STATUS: CHECKING" else if (problems == 0) "CORE STATUS: ALL CHECKS PASSED"
            else "CORE STATUS: $problems NEED ATTENTION", if (problems == 0) Ui.GREEN else Ui.AMBER)

        val prefs = Brain.prefs(this)
        val speech = panel("Speech (voice in and out)")
        speech.addView(LinearLayout(this).apply {
            addView(picture(R.drawable.orb_talk), LinearLayout.LayoutParams(u(96), u(96)))
            addView(column(
                text("Hearing: ${if (hearing() == "ONLINE") "Online, Vosk as backup" else "Vosk (offline)"}", 13.5f, Ui.TEXT, true),
                text("Voice: ${if (Offline.active(context)) "Phone voice" else "Online voice, phone as backup"}", 13.5f, Ui.TEXT, true),
                text(Providers.voiceError.take(100), 11.5f, Ui.AMBER),
                text("Voice volume", 11.5f, Ui.MUTED),
                SeekBar(context).apply {
                    max = 90
                    progress = (prefs.getFloat("speech_volume", 0.9f) * 100).toInt() - 10
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {}
                        override fun onStartTrackingTouch(bar: SeekBar?) {}
                        override fun onStopTrackingTouch(bar: SeekBar) {
                            prefs.edit().putFloat("speech_volume", (bar.progress + 10) / 100f).apply()
                        }
                    })
                }
            ), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(12) })
        })
        add(speech)

        val hardware = panel("Hardware & Storage")
        fun tile(name: String, value: String) = column(text(name, 13.5f, Ui.TEXT, true), text(value, 11f, Ui.MUTED)).apply {
            background = shape("#1A2839", "#35495F", 9)
            setPadding(u(10), u(9), u(10), u(9))
        }
        hardware.addView(row(tile("RAM", "$percent% used"), tile("Storage", "${Autopilot.freeGb(this)} GB free"),
            tile("Battery", "$level%"), gap = 9))
        hardware.addView(row(
            button("Flush Cache") {
                val count = cacheDir.listFiles()?.count { it.deleteRecursively() } ?: 0
                show("Cache", "Cleared $count temporary item(s).")
            },
            button("Restart Mic") { talk(WakeWordService.ACTION_STANDBY) },
            button("Diagnostics") { ask("run diagnostics") }, gap = 9),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(9) })
        add(hardware)

        val wake = panel("Wake Word")
        val threshold = prefs.getFloat("wake_word_threshold", 0.30f)
        wake.addView(text("openWakeWord • “Hey JARVIS” • ${if (Guardian.running) "Listening" else "Off"}", 13f, Ui.MUTED))
        val label = text(String.format(Locale.US, "Threshold: %.2f (lower hears more)", threshold), 12f, Ui.TEXT)
        wake.addView(label.apply { setPadding(0, u(8), 0, 0) })
        wake.addView(SeekBar(this).apply {
            max = 40
            progress = (threshold * 100).toInt() - 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    label.text = String.format(Locale.US, "Threshold: %.2f (lower hears more)", (value + 20) / 100f)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar) {
                    prefs.edit().putFloat("wake_word_threshold", (bar.progress + 20) / 100f).apply()
                    if (Guardian.running && !WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
                }
            })
        })
        add(wake)
    }

    // ---------- vision ----------

    private fun vision() {
        heading("Spatial Vision Intelligence", "Managed by Specialist VISION • Live camera and object recognition")
        orb(R.drawable.orb_vision_core, 250, false, 6)
        val allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        badge(if (allowed) "VISION CORE: CAMERA FEED" else "VISION CORE: CAMERA NOT ALLOWED", Ui.GREEN)

        val live = panel("Live Camera")
        if (allowed) {
            val view = feed ?: CameraFeed(this).also { feed = it; it.start() }
            live.addView(view, LinearLayout.LayoutParams(-1, u(230)))
            live.addView(buttons(
                button(if (view.running || feed != null) "⏸ / ▶ Stream" else "Start") {
                    if (view.running) view.stop() else view.start()
                },
                button("Capture Frame") { analyse() },
                button("Switch Camera") { view.flip() }
            ).apply { setPadding(0, u(10), 0, 0) })
        } else live.addView(button("Allow camera") { cameraAllowed() })
        add(live)

        val found = panel("Detected Objects")
        found.addView(text(if (busy) "Looking…" else seen.ifEmpty { "Tap Capture Frame. The picture is sent to the AI to name what is in it." }, 13f,
            if (seen.isEmpty()) Ui.MUTED else Ui.TEXT))
        add(found)
    }

    private fun analyse() {
        val shot = feed?.takeIf { it.running }?.bitmap ?: return show("Camera", "Start the stream first.")
        val bytes = ByteArrayOutputStream().also { shot.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        val file = Attachment("camera.jpg", "image/jpeg", Base64.encodeToString(bytes, Base64.NO_WRAP), null, null, bytes.size.toLong())
        command("vision") {
            Brain.reply(applicationContext, "What objects are in this photo? One per line: name and how sure you are.", file)
                .also { seen = it.take(1200) }
        }
    }

    private fun <T> feed(key: String, cache: HashMap<String, kotlin.Pair<Long, List<T>>>, age: Long, work: () -> List<T>): List<T>? {
        val saved = cache[key]
        if (saved != null && System.currentTimeMillis() - saved.first < age) return saved.second
        if (key !in failures && loading.add(key)) {
            Thread {
                val result = runCatching(work)
                main.post {
                    loading.remove(key)
                    result.onSuccess { cache[key] = System.currentTimeMillis() to it }
                    result.onFailure { failures[key] = it.message.orEmpty() }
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
        add(if (key in failures) card("Could not load", failures[key].orEmpty().ifEmpty { "Check your internet connection." } +
            "\nTap to try again.", "warn", HudDesign.AMBER) { failures.clear(); render() }
        else card("Loading…", "Fetching the latest list.", "clock"), 10)
    }

    private fun sportsScreen() {
        subtitle.text = "SPORTS • TAP A MATCH FOR ITS SCORECARD"
        chips(*Feeds.SPORTS.keys.map { name ->
            (if (name == sport) "■ $name" else name) to { sport = name; failures.clear(); render() }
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
                if (live) HudDesign.GREEN else HudDesign.CYAN) {
                scorecard(game)
            }, 9)
        }
        chips("Refresh" to { matches.remove(chosen); failures.clear(); render() },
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


    private fun settingsScreen() {
        
        val prefs = Brain.prefs(this)
        val strong = prefs.getString("smart_model", "gemini-3.8-flash").orEmpty()
        val fast = prefs.getString("model", "gemini-3.5-flash-lite").orEmpty()
        val talkOver = prefs.getBoolean("talk_over_v2", false)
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
        agents.line("High-Risk Actions", "ALWAYS ASK", null) { show("Audit log", audit()) }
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
        add(row(card("Voice lock", if (SpeakerId.enabled(this)) "On" else "Off", "voiceid") { voiceLock() },
            card("Phone permissions", "Background and alerts", "shield") { Dialogs.permissions(this) }), 10)
        add(row(card("Backup memories", "Save to Downloads", "note") { Dialogs.backup(this) },
            card("Activity", "Which model answered", "clock") {
                show("Activity", Brain.activity(this).joinToString("\n\n"))
            }), 10)
        add(row(card("Missions", "Plans and approvals") { screen(MissionsActivity::class.java) },
            card("Memories", "What JARVIS saved") { memories() }), 10)
        add(row(card("Audit log", "Missions and background work") { show("Audit log", audit()) },
            card("API keys", "Voice, search and AI") { screen(KeysActivity::class.java) }), 10)
        val online = Brain.prefs(this).getBoolean("cloud_hearing", true)
        chips((if (online) "Online hearing: on" else "Online hearing: off") to {
            Brain.prefs(this).edit().putBoolean("cloud_hearing", !online).apply(); render()
        })
        chips("Background check" to { command("background check") }, "Voice log" to { command("voice log") },
            "Clear chat" to { command("clear chat") })
    }

    private fun speak(words: String, done: () -> Unit = {}) {
        // While a voice conversation is running, the voice service does the talking
        if (WakeWordService.conversing) return done()
        val clean = words.substringBefore('\u0002').substringBefore("\n\nSource").take(20000)
        Providers.speak(this, clean, { done() }, { done() })
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 2) return render()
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

}
