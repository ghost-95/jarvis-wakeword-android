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
        private val holdings = HashMap<String, kotlin.Pair<Long, List<String>>>()
        private var insight = ""
        private var seen = ""
    }

    private lateinit var root: FrameLayout
    private var scene: SceneView? = null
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

    /** Home screen buttons made by an older version need the new secret. */
    private fun refreshWidgets() = runCatching {
        val manager = android.appwidget.AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(android.content.ComponentName(this, TalkWidget::class.java))
        if (ids.isNotEmpty()) TalkWidget().onUpdate(this, manager, ids)
    }

    /** A request that arrived with the intent which opened the screen. */
    private fun receive(source: Intent) {
        // Another app may share files here, but may not give commands
        if (!Guard.trusted(this, source)) {
            source.removeExtra("screen")
            source.removeExtra("action")
        }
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

    private fun signature() = "$tab $busy ${SceneView.reading?.degrees} ${Missions.stamp(this)} ${Brain.log.size} ${Team.pending(this)} " +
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
        // Arm wake-word detection without starting a conversation.
        if (Brain.prefs(this).getBoolean("auto_listen", true) &&
            !Guardian.running &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) talk(WakeWordService.ACTION_STANDBY)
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
        // Closing the screen must not interrupt background voice.
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (tab == "HOME") super.onBackPressed() else open(if (tab.startsWith("AGENT:")) "AGENTS" else "HOME")
    }

    /** Older screen names still arrive from voice commands and notifications. */
    private fun open(name: String) {
        val next = when (name) {
            "CHAT", "VOICE", "COMMUNICATION", "SEARCH", "CODE LAB" -> "TALK"
            "FINANCIAL" -> "FINANCE"
            "SECURITY", "VORTEX" -> "SETTINGS"
            "MISSIONS" -> return screen(MissionsActivity::class.java)
            "GRAPH" -> return screen(GraphActivity::class.java)
            "AI_CENTRE" -> "AI_CENTRE"
            "HOME", "AGENTS", "TALK", "FINANCE", "SYSTEM", "VISION", "SETTINGS", "SPORTS" -> name
            else -> if (name.startsWith("AGENT:")) name else "AGENTS"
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
            val answer = try { work() } catch (e: Exception) {
                FaultLog.add(applicationContext, "The screen", e.message)
                "Something went wrong: ${e.message}"
            }
            main.post {
                busy = false
                latency = SystemClock.elapsedRealtime() - began
                if (!isDestroyed) {
                    render()
                    speak(answer)
                    if (Documents.takeAsk()) documentChoices()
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
        if (selectedFiles.isEmpty() && Spoken.isHush(words)) {
            input.setText("")
            Providers.stop()
            if (WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
            return
        }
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

    private fun documentChoices() {
        val choices = DocumentText.Choice.values()
        AlertDialog.Builder(this).setTitle(Documents.pending() ?: return)
            .setItems(arrayOf("Open", "Share", "Save to Downloads", "Discard")) { _, at ->
                android.widget.Toast.makeText(this, Documents.act(this, choices[at]), android.widget.Toast.LENGTH_LONG).show()
            }.show()
    }

    // ---------- sizes, text and cards, measured on the design images ----------

    private val contentWidth by lazy {
        val screen = resources.displayMetrics
        minOf(screen.widthPixels, screen.heightPixels, (600 * screen.density).toInt())
    }
    private val k by lazy { contentWidth / 490f }
    private fun u(v: Number) = (v.toFloat() * k).toInt()
    private fun argb(value: String) = Ui.color(value)
    private val fontScale by lazy { Brain.prefs(this).getFloat("font_scale", 1f) }
    private val fontFamily by lazy { Brain.prefs(this).getString("font_family", "sans-serif").orEmpty() }

    private fun choose(title: String, names: List<String>, pick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(names.toTypedArray()) { _, at -> pick(at) }.show()
    }

    private fun agentVoices() = choose("Fish Audio voice for…", Crew.ROLES.keys.toList()) { at ->
        val name = Crew.ROLES.keys.toList()[at]
        val key = "fish_voice_$name"
        val box = EditText(this).apply {
            hint = "Voice ID (blank = main voice)"
            setText(Brain.prefs(this@HudActivity).getString(key, ""))
        }
        AlertDialog.Builder(this).setTitle(name).setView(box).setPositiveButton("Save") { _, _ ->
            Brain.prefs(this).edit().putString(key, box.text.toString().trim()).apply()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun text(value: String, size: Float = 14f, color: String = Ui.TEXT, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k * fontScale)
            setTextColor(argb(color))
            typeface = Typeface.create(fontFamily, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun shape(fill: String, border: String, radius: Number = 12, width: Float = 1.2f) =
        GradientDrawable().apply {
            setColor(argb(fill))
            cornerRadius = u(radius).toFloat()
            setStroke(maxOf(1, u(width)), argb(border))
        }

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
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * k * fontScale)
        typeface = Typeface.create(fontFamily, Typeface.NORMAL)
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
        Missions.wake(this)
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

        input = field("Write anything…").apply {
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
        val plus = text("+", 26f, Ui.CYAN).apply {
            gravity = Gravity.CENTER
            background = shape(Ui.CARD, "#3A5570", 24)
            contentDescription = "Attach"
            setOnClickListener { addMenu() }
        }
        val mic = FrameLayout(this).apply {
            background = shape("#123246", Ui.CYAN, 22, 2f)
            contentDescription = "Talk, interrupt or send. Hold to end."
        }
        fun face(typed: Boolean) {
            mic.removeAllViews()
            mic.addView(TabIcon(this, if (typed) "send" else "mic", true),
                FrameLayout.LayoutParams(u(24), u(24), Gravity.CENTER))
        }
        face(false)
        mic.setOnClickListener {
            if (input.text.isNotBlank() || attachments.isNotEmpty()) submit()
            else if (WakeWordService.conversing) {
                Providers.stop()
                talk(WakeWordService.ACTION_INTERRUPT)
            } else talk(WakeWordService.ACTION_TALK)
        }
        mic.setOnLongClickListener {
            Providers.stop()
            talk(WakeWordService.ACTION_STANDBY)
            true
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = face(!s.isNullOrBlank())
        })
        val messageRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(plus, LinearLayout.LayoutParams(u(46), u(46)))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = shape(Ui.CARD, "#3A5570", 26)
                setPadding(u(18), u(5), u(5), u(5))
                addView(input, LinearLayout.LayoutParams(0, -2, 1f))
                addView(mic, LinearLayout.LayoutParams(u(42), u(42)))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(10) })
        }
        talkBar = column(fileChip, messageRow).apply {
            setPadding(u(16), u(8), u(16), u(10))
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
            addView(SceneView(context).also { scene = it }, FrameLayout.LayoutParams(-1, -1))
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
        refreshWidgets()
        if (state == null) receive(intent)
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        val selected = if (tab in listOf("HOME", "AGENTS", "TALK", "FINANCE", "SYSTEM")) tab
            else if (tab == "VISION" || tab.startsWith("AGENT:")) "AGENTS" else if (tab == "SETTINGS" || tab == "AI_CENTRE") "SYSTEM" else "HOME"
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
        scene?.refresh()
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
            "AGENTS" -> "SYSTEM $online • 7 SPECIALISTS"
            "TALK" -> if (Brain.prefs(this).getBoolean("hands_free", false)) "HANDSFREE VOICE MODE • CONTINUOUS"
                else "VOICE & CHAT • ${voiceState.uppercase()}"
            "FINANCE" -> "FINANCE • STRANGE ACTIVE • MARKET INTELLIGENCE"
            "SYSTEM" -> "SYSTEM • DIAGNOSTICS & HARDWARE TELEMETRY"
            "AI_CENTRE" -> "AI PROVIDERS • CONTROL CENTRE"
            "VISION" -> "VISION • CAMERA & OBJECT RECOGNITION"
            "SPORTS" -> "SPORTS • LIVE SCORES"
            else -> if (tab.startsWith("AGENT:")) "AGENT VIEW • ${tab.removePrefix("AGENT:")} ACTIVE" else "SYSTEM SETTINGS"
        }
        when (tab) {
            "HOME" -> pills("LATENCY" to speed(), "HEARING" to hearing(), "AGENTS" to "7")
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
            "AI_CENTRE" -> aiCentreScreen()
            else -> if (tab.startsWith("AGENT:")) agentPage(tab.removePrefix("AGENT:")) else settingsScreen()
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
        weatherCard()
        orb(R.drawable.orb_home, 260, top = 4)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (hour) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; else -> "evening" }
        val name = displayName()
        add(text("Good $part${if (name.isEmpty()) "" else ", $name"}.", 28f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }, 0)
        val problems = report?.problems?.size
        add(text(if (problems == null) "Checking the system…" else if (problems == 0) "Ready when you are. All checks passed."
            else "$problems item(s) need attention. Tap to see.", 13.5f, if ((problems ?: 0) > 0) Ui.AMBER else Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setOnClickListener { open("SYSTEM") }
        }, 4)
        waitingForYou()
        overview()
        network()
        phoneStatus()
        add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(Ui.CARD, Ui.EDGE, 12)
            setPadding(u(15), u(13), u(12), u(13))
            addView(capture, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon("mic", true, 26) { talk(WakeWordService.ACTION_TALK) })
        }, 12)
    }

    private fun displayName() = Brain.prefs(this).getString("address", "").orEmpty()
        .ifBlank { userName().replaceFirstChar { it.uppercase() } }

    private fun weatherCard() {
        val now = java.util.Date()
        val reading = SceneView.reading
        add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(Ui.CARD, Ui.EDGE, 14)
            setPadding(u(15), u(12), u(15), u(12))
            addView(column(
                text(java.text.SimpleDateFormat("EEEE, MMM d", Locale.US).format(now).uppercase(), 15f, Ui.TEXT, true),
                text(java.text.SimpleDateFormat("h:mm a", Locale.US).format(now), 12f, Ui.MUTED)
            ), LinearLayout.LayoutParams(0, -2, 1f))
            addView(column(
                text(reading?.let { "${it.degrees}°C • ${Style.weather(it.code).name}" } ?: "WEATHER —", 15f, Ui.TEXT, true),
                text(reading?.let {
                    "${it.humidity}% humid • ${it.wind} km/h" + (it.air?.let { air -> " • AQI $air (US)" } ?: "")
                } ?: "Needs location and internet", 11.5f, Ui.MUTED)
            ))
            setOnClickListener {
                if (reading == null) requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
                else ask("weather")
            }
        }, 12)
    }

    private fun overview() {
        val reminders = runCatching { JSONArray(Brain.prefs(this).getString("reminders", "[]")) }.getOrDefault(JSONArray())
        val clock = java.text.SimpleDateFormat("h:mm a", Locale.US)
        val today = (0 until reminders.length()).mapNotNull { reminders.optJSONObject(it) }
            .filter { sameDay(it.optLong("time")) && it.optLong("time") >= System.currentTimeMillis() }
            .sortedBy { it.optLong("time") }
        val decisions = Team.pending(this).size + Missions.all(this).count { it.optString("status") == "WAITING_FOR_APPROVAL" } +
            (if (Missions.needingPermission(this) != null) 1 else 0)
        val box = panel("DAILY OVERVIEW & TASKS")
        box.addView(text("$decisions decision(s) waiting • ${today.size} reminder(s) left today", 13.5f))
        box.addView(buttons(button("Daily brief") { ask("brief me") }, button("All reminders") { ask("show reminders") })
            .apply { setPadding(0, u(9), 0, u(4)) })
        today.take(3).forEachIndexed { i, item ->
            box.addView(text("${if (i == 0) "◉" else "○"}  ${item.optString("text")} — ${clock.format(item.optLong("time"))}",
                13.5f, if (i == 0) Ui.TEXT else Ui.MUTED).apply { setPadding(0, u(6), 0, 0) })
        }
        add(box, 12)
    }

    private fun network() {
        val box = panel("ACTIVE AGENTS NETWORK")
        box.addView(row(*AgentPages.names.map { name ->
            column(
                picture(AgentPages.art(name)),
                text(name, 9f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; setSingleLine(true) }
            ).apply {
                getChildAt(0).layoutParams = LinearLayout.LayoutParams(-1, u(46))
                setOnClickListener { open("AGENT:$name") }
            }
        }.toTypedArray(), gap = 5))
        box.addView(button("Explore 7 Specialists →", "#B7A7FF", "#221F3D") { open("AGENTS") },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(10) })
        add(box, 12)
    }

    private fun phoneStatus() {
        val battery = Autopilot.battery(this)
        val (memory, _, _) = usedMemory()
        val store = android.os.StatFs(filesDir.path)
        val used = (100 - store.availableBytes * 100 / maxOf(1L, store.totalBytes)).toInt()
        val box = panel("PHONE STATUS")
        box.addView(row(*listOf(Triple("Battery", battery, Ui.GREEN), Triple("Storage", used, "#5B9BF0"),
            Triple("Memory", memory, "#F29A4B")).map { (name, value, tint) ->
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Ring(context, value / 100f, tint), LinearLayout.LayoutParams(u(40), u(40)))
                addView(column(text(name, 11.5f, Ui.MUTED), text("$value%", 16f, Ui.TEXT, true)),
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(8) })
            }
        }.toTypedArray(), gap = 8))
        box.setOnClickListener { open("SYSTEM") }
        add(box, 12)
    }

    // ---------- agents ----------

    private fun agents() {
        heading("Agents Network", "7 specialists around the J.A.R.V.I.S. core • Tap one to open its page")
        add(OrbitView(this, if (busy) "XAVIER" else if (voiceState != WakeWordService.STATE_STANDBY) "FRIDAY" else "") {
            if (it == "JARVIS") agentSheet(it) else open("AGENT:$it")
        }, 14, 6)
        val problems = report?.problems?.size
        val box = panel()
        box.addView(text(if (problems == null) "CHECKING THE SYSTEM…" else if (problems == 0) "ALL SYSTEM CHECKS PASSED"
            else "$problems ITEM(S) NEED ATTENTION", 14f, Ui.TEXT, true).apply { gravity = Gravity.CENTER })
        box.addView(text("Tap an agent to open its dashboard", 12f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        add(box, 8)
    }

    private fun act(action: String) {
        val value = action.substringAfter(':')
        when (action.substringBefore(':')) {
            "ask" -> ask(value)
            "fill" -> fill(value)
            "open" -> open(value)
            else -> when (value) {
                "talk" -> talk(WakeWordService.ACTION_TALK)
                "voicelock" -> voiceLock()
                "missions" -> screen(MissionsActivity::class.java)
                "permissions" -> Dialogs.permissions(this)
                "graph" -> screen(GraphActivity::class.java)
                "memories" -> memories()
            }
        }
    }

    /** A full-width picture from the design. */
    private fun banner(art: Int, height: Int) = orb(art, height, false, 2).also {
        (it.layoutParams as LinearLayout.LayoutParams).apply { marginStart = 0; marginEnd = 0 }
    }

    /** Labelled values side by side, with a line between them. */
    private fun cells(items: List<kotlin.Pair<String, String>>) = LinearLayout(this).apply {
        items.forEachIndexed { i, (label, value) ->
            if (i > 0) addView(View(context).apply { setBackgroundColor(argb(Ui.EDGE)) },
                LinearLayout.LayoutParams(maxOf(1, u(1)), -1).apply { marginStart = u(8); marginEnd = u(8) })
            addView(column(text(label, 10.5f, Ui.MUTED), text(value, 13f, Ui.TEXT, true)),
                LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun agentPage(name: String) {
        val page = AgentPages.page(this, name)
        add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(column(
                text("‹ AGENTS NETWORK", 13f, Ui.CYAN, true),
                text("AGENTS > ${page.name}", 12f, Ui.MUTED)
            ).apply { setOnClickListener { open("AGENTS") } }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(cells(listOf("CORE" to if (Offline.active(context)) "OFFLINE" else "ONLINE", "LATENCY" to speed())).apply {
                background = shape(Ui.CARD, Ui.EDGE, 8)
                setPadding(u(10), u(5), u(10), u(5))
            }, LinearLayout.LayoutParams(u(170), -2))
        }, 10)
        banner(page.art, 196)
        add(text(page.name, 24f, page.tint, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
        }, 0)
        badge("ROLE: ${page.role.uppercase()}", page.tint)
        fun card(title: String, fill: LinearLayout.() -> Unit) = add(panel(title).apply(fill), 10)
        card("") { addView(cells(page.stats)) }
        card("Core Capabilities & ${page.focus}") {
            page.capabilities.forEach { addView(text("•  $it", 13f).apply { setPadding(0, u(3), 0, 0) }) }
        }
        card(page.tasksTitle) {
            page.tasks.forEach { addView(text(it, 13f).apply { setPadding(0, u(4), 0, 0) }) }
        }
        card(page.logTitle) {
            val line = SoundWave(context)
            if (name == "FRIDAY") wave = line
            addView(line, LinearLayout.LayoutParams(-1, u(36)))
            addView(text("${page.name}: ${page.says}", 12.5f, Ui.MUTED).apply { setPadding(0, u(8), 0, 0) })
        }
        card("Metrics & Health") { addView(cells(page.metrics)) }
        add(row(*page.actions.map { (label, action) -> button(label) { act(action) } }.toTypedArray(), gap = 8), 12)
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
        add(text("ARC REACTOR CORE", 12f, Ui.CYAN, true).apply { gravity = Gravity.CENTER }, 10)
        orb(R.drawable.orb_reactor, 260, top = 2)
        hero?.spin = WakeWordService.conversing
        add(text(if (busy) "THINKING…" else if (voiceState == WakeWordService.STATE_STANDBY) "SAY “HEY JARVIS”"
            else "${voiceState.uppercase()} • FRIDAY", 13f, Ui.CYAN, true).apply { gravity = Gravity.CENTER }, 2)
        val line = SoundWave(this)
        wave = line
        add(line, 6, 0, u(48))
        hero?.busy = busy
        val free = Brain.prefs(this).getBoolean("hands_free", false)
        add(text(if (free) "HANDSFREE CONVERSATION ON • tap to turn off" else "Tap here for hands-free conversation",
            12f, Ui.CYAN, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                Brain.prefs(context).edit().putBoolean("hands_free", !free).putBoolean("follow_up", true).apply()
                if (!free) talk(WakeWordService.ACTION_TALK)
                render()
            }
        }, 4)
        add(text(if (busy) Brain.stage.ifEmpty { "Working on it…" } else voiceText.take(300), 14f, Ui.MUTED)
            .apply { gravity = Gravity.CENTER }, 6)
        waitingForYou()

        add(text("LIVE CONVERSATION TRANSCRIPT", 13f, Ui.MUTED, true), 16)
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
                    addView(text(Crew.shown(Brain.agentOf(entry)).let { if (it == Crew.SELF) "J.A.R.V.I.S." else "J.A.R.V.I.S. • $it" }, 13f, Ui.TEXT, true),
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

    private fun removeHolding() {
        val all = Portfolios.all(this)
        if (all.isEmpty()) return choose("Your portfolio is empty", emptyList()) {}
        choose("Delete which holding?", all.map { "${it.name} (${it.kind.label})" }) { at ->
            AlertDialog.Builder(this).setMessage("Delete ${all[at].name} from your portfolio?")
                .setPositiveButton("Delete") { _, _ ->
                    Portfolios.remove(this, all[at])
                    render()
                }.setNegativeButton("Keep", null).show()
        }
    }

    private fun finance() {
        val prices = feed("coins", coins, 120_000) {
            val json = JSONObject(get("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum" +
                "&vs_currencies=usd&include_24hr_change=true"))
            listOf("BTC" to "bitcoin", "ETH" to "ethereum").map { (short, id) ->
                val item = json.getJSONObject(id)
                String.format(Locale.US, "%s: $%,.0f (%+.1f%%)", short, item.getDouble("usd"), item.getDouble("usd_24h_change"))
            }
        }
        val watched = Skills.watched(this).filter { it.optString("kind") == "stocks" }.map { it.optString("name").uppercase() }
        banner(R.drawable.hero_finance, 245)
        badge("STRANGE CORE: LIVE MARKET FEED", Ui.AMBER)
        val holdingCount = Portfolios.all(this).size
        add(panel().apply {
            addView(cells(listOf("PORTFOLIO" to "$holdingCount holding(s)", "WATCHLIST" to "${watched.size} stock(s)")))
            addView(text(prices?.joinToString("   ") ?: "Loading prices…", 11.5f, Ui.GREEN).apply { setPadding(0, u(8), 0, 0) })
        }, 10)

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

        val owned = panel("Portfolio")
        val saved = Brain.prefs(this).getString("portfolio", "").orEmpty()
        val value = feed("portfolio$saved", holdings, 300_000) { listOf(Portfolios.summary(applicationContext)) }
        owned.addView(text(value?.firstOrNull() ?: failures["portfolio$saved"] ?: "Loading…", 13f))
        owned.addView(buttons(button("Add holding") { fill("add ") }, button("Import CSV") {
            fill("import portfolio")
            addMenu()
        }, button("Delete holding", Ui.RED) { removeHolding() }).apply { setPadding(0, u(10), 0, 0) })
        add(owned)

        val flow = panel("Resource Flow & Budget")
        val (used, limit) = Skills.budgetState(this)
        if (limit > 0) flow.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, u(10))
            addView(Ring(context, (used.toFloat() / limit).coerceAtMost(1f), if (used > limit) Ui.RED else Ui.GREEN),
                LinearLayout.LayoutParams(u(76), u(76)))
            addView(column(
                text("${used * 100 / limit}% of budget used", 15f, Ui.TEXT, true),
                text("₹$used of ₹$limit this month", 12.5f, Ui.MUTED)
            ), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u(14) })
        })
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
        advice.addView(picture(R.drawable.orb_strange), LinearLayout.LayoutParams(u(56), u(56)))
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
        wake.addView(SoundWave(this), LinearLayout.LayoutParams(-1, u(40)))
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
        val content = column().apply { setPadding(u(16), u(4), u(16), u(20)) }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(16), u(12), u(12), u(8))
            addView(text(game.title, 18f, Ui.TEXT, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("✕", 22f, Ui.MUTED).apply {
                setPadding(u(14), u(4), u(8), u(4))
                setOnClickListener { dialog.dismiss() }
            })
        }
        var again: Runnable? = null

        fun cells(row: List<String>, size: Float, color: String, bold: Boolean) = LinearLayout(this).apply {
            setPadding(0, u(6), 0, u(6))
            row.forEachIndexed { i, value ->
                val cell = text(value, size, color, bold)
                if (i == 0) {
                    // A dismissal sits under the batter's name in smaller grey text
                    val styled = android.text.SpannableString(value)
                    val cut = value.indexOf('\n')
                    if (cut > 0) {
                        styled.setSpan(android.text.style.RelativeSizeSpan(0.82f), cut, value.length, 0)
                        styled.setSpan(android.text.style.ForegroundColorSpan(argb(Ui.MUTED)), cut, value.length, 0)
                    }
                    cell.text = styled
                    addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                } else {
                    cell.gravity = Gravity.END
                    addView(cell, LinearLayout.LayoutParams(if (row.size <= 2) -2 else u(if (row.size <= 3) 80 else 40), -2))
                }
            }
        }

        fun draw(tables: List<Feeds.Table>) {
            content.removeAllViews()
            content.addView(text(game.state, 12.5f, if (game.state.startsWith("LIVE")) Ui.GREEN else Ui.MUTED, true))
            if (tables.isEmpty()) content.addView(text(game.score.ifBlank { "ESPN has no scorecard for this match yet." },
                15f).apply { setPadding(0, u(12), 0, 0) })
            tables.forEachIndexed { index, table ->
                val box = panel()
                box.addView(text(table.title.uppercase(), 11.5f, Ui.CYAN, true))
                if (table.columns.isNotEmpty()) box.addView(cells(table.columns, 11.5f, Ui.MUTED, true))
                table.rows.forEach { row ->
                    box.addView(View(this).apply { setBackgroundColor(argb(Ui.EDGE)) }, LinearLayout.LayoutParams(-1, 1))
                    // The first block is the score itself, so it is larger
                    box.addView(cells(row, if (index == 0 && table.columns.isEmpty()) 18f else 13f, Ui.TEXT,
                        index == 0 && table.columns.isEmpty()))
                }
                content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = u(12) })
            }
        }

        fun load() {
            again?.let { main.removeCallbacks(it) }
            Thread {
                val result = runCatching { Feeds.scorecard(game) }
                main.post {
                    if (!dialog.isShowing || isDestroyed) return@post
                    result.onSuccess { draw(it) }
                    result.onFailure {
                        // A failed refresh keeps the last card on screen
                        if (content.childCount <= 1) draw(emptyList())
                    }
                    if (game.state.startsWith("LIVE")) again = Runnable { if (dialog.isShowing) load() }
                        .also { main.postDelayed(it, 20000) }
                }
            }.start()
        }

        val root = column(top).apply {
            setBackgroundColor(argb(Ui.BG))
            addView(ScrollView(context).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row(button("Refresh") { load() },
                button("Open ESPN ↗") { web(game.link.ifEmpty { "https://www.espn.in" }) }).apply {
                setPadding(u(16), u(8), u(16), u(12))
            })
        }
        content.addView(text("Loading scorecard…", 13f, Ui.MUTED))
        dialog.setOnDismissListener { again?.let { main.removeCallbacks(it) } }
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.apply {
            setLayout(-1, -1)
            statusBarColor = argb(Ui.BG)
            navigationBarColor = argb(Ui.BG)
        }
        load()
    }



    /**
     * AI Control Centre v1.
     * Provider preferences only; routing is enabled in a later release.
     */

    private fun aiControlCentre() {
        open("AI_CENTRE")
    }

    private fun aiCentreScreen() {
        val prefs = Brain.prefs(this)
        val selected = prefs.getString("ai_provider", "auto") ?: "auto"
        val ready = Keys.ready(this)

        add(
            text("‹ BACK TO SETTINGS", 14f, Ui.CYAN, true).apply {
                setPadding(u(4), u(12), u(4), u(12))
                setOnClickListener { open("SETTINGS") }
            },
            10
        )

        heading(
            "AI Control Centre",
            "Manage your preferred intelligence providers."
        )

        val overview = panel("J.A.R.V.I.S. INTELLIGENCE CORE")

        overview.addView(
            text("PREFERRED PROVIDER", 11f, Ui.MUTED, true)
        )

        overview.addView(
            text(
                if (selected == "auto") "Automatic"
                else Routing.label(selected),
                22f,
                Ui.CYAN,
                true
            ).apply {
                setPadding(0, u(8), 0, u(8))
            }
        )

        overview.addView(
            text(
                "Provider selection is saved locally. " +
                "Actual availability depends on the configured " +
                "API and routing support.",
                13f,
                Ui.MUTED
            )
        )

        add(overview, 14)

        add(
            text("AVAILABLE PROVIDER SETTINGS", 14f, Ui.CYAN, true),
            22
        )

        val ids = listOf("auto") + Routing.PROVIDERS

        ids.forEach { id ->
            val label = if (id == "auto")
                "Automatic selection"
            else Routing.label(id)

            val chosen = selected == id

            val status = when {
                id == "auto" -> "Uses configured routing"
                id in ready -> "API key saved"
                else -> "No API key detected"
            }

            val box = panel()

            if (chosen) {
                box.background = shape(
                    "#173747",
                    "#65DFFF",
                    14,
                    2f
                )
            }

            val top = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
            }

            val labels = column(
                text(label, 16f, Ui.TEXT, true),
                text(
                    status,
                    12f,
                    if (id in ready) Ui.GREEN else Ui.MUTED
                )
            )

            top.addView(
                labels,
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            top.addView(
                text(
                    if (chosen) "SELECTED" else "SELECT",
                    12f,
                    Ui.CYAN,
                    true
                ).apply {
                    setPadding(u(8), u(8), u(8), u(8))
                }
            )

            box.addView(top)

            box.setOnClickListener {
                prefs.edit()
                    .putString("ai_provider", id)
                    .apply()
                render()
            }

            add(box, 10)
        }

        val tools = panel("PROVIDER MANAGEMENT")

        tools.addView(
            button("Manage API keys") {
                startActivity(
                    Intent(this, KeysActivity::class.java)
                )
            }
        )

        tools.addView(
            text(
                "A saved API key does not guarantee that " +
                "the provider is connected or responding.",
                12f,
                Ui.MUTED
            ).apply {
                setPadding(0, u(12), 0, 0)
            }
        )

        add(tools, 18)

        val voice = panel("VOICE INTELLIGENCE")

        voice.addView(
            text(
                "Current speech and wake-word systems remain unchanged.",
                13f,
                Ui.TEXT
            )
        )

        voice.addView(
            text(
                "Future integrations: ElevenLabs, Whisper " +
                "and additional speech providers.",
                12f,
                Ui.MUTED
            ).apply {
                setPadding(0, u(8), 0, 0)
            }
        )

        add(voice, 12)
    }

    private fun settingsScreen() {
        val prefs = Brain.prefs(this)
        add(text("‹ BACK TO HOME", 14f, Ui.CYAN, true).apply { setOnClickListener { open("HOME") } }, 10, 16)
        add(text("J.A.R.V.I.S. > SYSTEM SETTINGS", 11.5f, Ui.MUTED), 6, 16)

        fun line1() = View(this).apply { setBackgroundColor(argb(Ui.EDGE)) }
        fun section(title: String) = column(
            text(title, 13.5f, Ui.TEXT, true).apply { setPadding(u(14), u(10), u(14), u(10)) }
        ).apply { background = shape(Ui.CARD, Ui.EDGE, 12) }
        fun LinearLayout.line(name: String, value: String, on: Boolean?, click: () -> Unit) {
            addView(line1(), LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(14), u(11), u(14), u(11))
                addView(text(name, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(text(value, 12.5f, Ui.MUTED).apply { gravity = Gravity.END; maxWidth = u(190) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = u(8) })
                if (on == null) addView(text("  ›", 16f, Ui.MUTED))
                else addView(FrameLayout(context).apply {
                    background = shape(if (on) "#1E6C8C" else "#1B2A3A", if (on) "#6FE0FF" else "#41566A", 11)
                    addView(View(context).apply { this.background = shape(if (on) "#C8F6FF" else "#8AA0B4", "#FFFFFF", 9) },
                        FrameLayout.LayoutParams(u(18), u(18), Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START)
                            .apply { marginStart = u(2); marginEnd = u(2) })
                }, LinearLayout.LayoutParams(u(42), u(22)).apply { marginStart = u(8) })
                setOnClickListener { click() }
            })
        }
        fun LinearLayout.flag(name: String, key: String, fallback: Boolean, value: String = "") {
            val on = prefs.getBoolean(key, fallback)
            line(name, value, on) { prefs.edit().putBoolean(key, !on).apply(); render() }
        }
        fun edit(title: String, key: String, value: String) {
            val box = EditText(this).apply { setText(value) }
            AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("Save") { _, _ ->
                prefs.edit().putString(key, box.text.toString().trim()).apply(); render()
            }.setNegativeButton("Cancel", null).show()
        }

        val name = displayName()
        val profile = column(
            text("USER PROFILE: ${name.ifEmpty { "SET YOUR NAME" }.uppercase()}", 16f, Ui.TEXT, true),
            text(if (SpeakerId.enabled(this)) "Voice lock on" else "Voice lock off", 12.5f, Ui.MUTED)
        ).apply {
            background = shape(Ui.CARD, Ui.EDGE, 12)
            setPadding(u(15), u(13), u(15), u(13))
            setOnClickListener { edit("What should I call you?", "address", name) }
        }
        add(profile, 10, 16)

        val auto = Autopilot.on(this)
        val strong = prefs.getString("smart_model", "gemini-3.8-flash").orEmpty()
        val fast = prefs.getString("model", "gemini-3.5-flash-lite").orEmpty()
        val agents = section("AGENT MATRIX CONFIGURATION")
        agents.line(
            "AI Control Centre",
            "Providers and routing",
            null
        ) { aiControlCentre() }

        agents.line("Autopilot", if (auto) "Running" else "Off", auto) { Autopilot.set(this, !auto); render() }
        agents.line("Primary reasoning engine", strong, null) { edit("Strong model", "smart_model", strong) }
        agents.line("Fallback model", fast, null) { edit("Fast model", "model", fast) }
        agents.line("Gemini and search keys", if (Keys.has(this, "gemini") && Keys.has(this, "tavily")) "Saved" else "Missing",
            null) { Dialogs.keys(this) { render() } }
        agents.line("More API keys", "Add or test", null) { screen(KeysActivity::class.java) }
        add(agents, 10, 16)

        val voice = section("VOICE & NATURAL INTERACTION")
        val threshold = prefs.getFloat("wake_word_threshold", 0.30f)
        val levels = floatArrayOf(0.30f, 0.40f, 0.50f)
        val choice = if (threshold <= 0.35f) 0 else if (threshold <= 0.45f) 1 else 2
        voice.line("Wake-word sensitivity", listOf("High", "Balanced", "Low")[choice], null) {
            choose("Wake-word sensitivity", listOf("High — TV may trigger it", "Balanced", "Low — fewer false starts")) {
                prefs.edit().putFloat("wake_word_threshold", levels[it]).apply()
                if (Guardian.running && !WakeWordService.conversing) talk(WakeWordService.ACTION_STANDBY)
                render()
            }
        }
        voice.flag("Hands-free mode", "hands_free", false, "Keeps listening")
        voice.flag("Talk-over interruption", "talk_over_v2", false)
        voice.flag("Listen when app opens", "auto_listen", true)
        voice.flag("Online speech-to-text", "cloud_hearing", true)
        voice.flag("Quiet mode", "quiet", false)
        voice.line("Agent voices", "Choose", null) { agentVoices() }
        add(voice, 10, 16)

        val look = section("VISION, LOOK & HARDWARE")
        look.line("Camera vision", "Open", null) { open("VISION") }
        val family = Style.FONTS.firstOrNull { it.second == fontFamily }?.first ?: "Standard"
        val sizeName = Style.SIZES.firstOrNull { it.second == fontScale }?.first ?: "Normal"
        look.line("Font", family, null) {
            choose("Font", Style.FONTS.map { it.first }) {
                prefs.edit().putString("font_family", Style.FONTS[it].second).apply()
                recreate()
            }
        }
        look.line("Text size", sizeName, null) {
            choose("Text size", Style.SIZES.map { it.first }) {
                prefs.edit().putFloat("font_scale", Style.SIZES[it].second).apply()
                recreate()
            }
        }
        look.flag("Live sky and weather", "live_scene", true)
        look.flag("Fast search (not news or scores)", "fast_search", false)
        add(look, 10, 16)

        val safety = section("SECURITY, DATA & PRIVACY")
        safety.line("Voice lock", if (SpeakerId.enabled(this)) "On" else "Off", null) { voiceLock() }
        safety.line("High-risk actions", "Always ask", null) { show("Audit log", audit()) }
        safety.flag("Offline mode", "offline", false)
        safety.line("Phone permissions", "Background and alerts", null) { Dialogs.permissions(this) }
        safety.line("Backup memories", "To Downloads", null) { Dialogs.backup(this) }
        safety.line("Memories", "What I saved", null) { memories() }
        safety.line("Missions", "Plans and approvals", null) { screen(MissionsActivity::class.java) }
        safety.line("Activity", "Which model answered", null) { show("Activity", Brain.activity(this).joinToString("\n\n")) }
        add(safety, 10, 16)

        val about = section("ABOUT & TELEMETRY")
        about.line("Run system check", "${Autopilot.battery(this)}% • ${Autopilot.freeGb(this)} GB free", null) {
            command("run diagnostics")
        }
        about.line("Self test", "", null) { command("self test") }
        about.line("Background check", "", null) { command("background check") }
        about.line("Voice log", "", null) { command("voice log") }
        about.line("Clear chat", "", null) { command("clear chat") }
        add(about, 10, 16)
    }

    private fun speak(words: String, done: () -> Unit = {}) {
        // While a voice conversation is running, the voice service does the talking
        if (WakeWordService.conversing) return done()
        val clean = Spoken.text(words.substringBefore('\u0002').substringBefore("\n\nSource")).take(20000)
        Providers.speak(this, clean, { done() }, { done() })
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 2) return render()
        standby()
    }

    /** Wait for "Hey JARVIS" once the greeting is over. */
    private fun standby() {
        if (Brain.prefs(this).getBoolean("auto_listen", true) &&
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
                // Stay silent on launch. Listen only for the wake phrase.
                standby()
                askPermissions()
            }
        }.start()
    }

}
