package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream

class ChatActivity : Activity() {

    companion object {
        var visible = false
    }

    private lateinit var voiceStatus: TextView
    private var idle = true
    private var space = "HOME"
    private lateinit var tabs: LinearLayout
    private lateinit var chatRoot: LinearLayout
    private lateinit var voiceModeView: VoiceModeView
    private var voiceUiVisible = false
    private var pendingVoiceUi = false

    private val voiceStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WakeWordService.ACTION_STATUS) return

            val state = intent.getStringExtra(WakeWordService.EXTRA_STATE) ?: return
            if (::reactor.isInitialized) reactor.setMode(state)
            val detail = intent.getStringExtra(WakeWordService.EXTRA_TEXT).orEmpty()
            val level = intent.getFloatExtra(WakeWordService.EXTRA_LEVEL, 0f)

            if (state == WakeWordService.STATE_LISTENING ||
                state == WakeWordService.STATE_THINKING ||
                state == WakeWordService.STATE_SPEAKING) {
                agentHub?.dismiss()
                radial?.dismiss()
                showVoiceMode()
            }

            if (::voiceModeView.isInitialized && voiceUiVisible) {
                voiceModeView.update(state, detail, level)
            }
            if (state == WakeWordService.STATE_STOPPED && voiceUiVisible) {
                showChatMode()
            }

            idle = state == WakeWordService.STATE_STANDBY || state == WakeWordService.STATE_STOPPED
            updateLayout()

            voiceStatus.text = when (state) {
                WakeWordService.STATE_STANDBY ->
                    "◉  SAY “HEY JARVIS”"
                WakeWordService.STATE_LISTENING ->
                    if (detail.isBlank()) "◉  LISTENING…" else "◉  $detail"
                WakeWordService.STATE_THINKING ->
                    "✦  THINKING…"
                WakeWordService.STATE_SPEAKING ->
                    "♫  SPEAKING…  ·  Tap microphone to interrupt"
                WakeWordService.STATE_STOPPED ->
                    "○  VOICE SESSION STOPPED"
                WakeWordService.STATE_ERROR ->
                    "⚠  $detail"
                else -> "JARVIS"
            }
        }
    }


    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var fileLabel: TextView
    private var attachment: Attachment? = null
    private var tts: TextToSpeech? = null
    private var photoUri: Uri? = null
    private lateinit var reactor: OrbView
    private lateinit var greeting: TextView
    private lateinit var menuButton: View
    private lateinit var titleView: TextView

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun shape(color: String) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        setStroke(dp(1), Color.argb(90, 85, 200, 230))
        cornerRadius = dp(14).toFloat()
    }

    private fun button(label: String, color: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = shape(color)
        minWidth = dp(46)
        minHeight = dp(46)
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { action() }
    }

    private fun iconButton(icon: Int, color: String, action: () -> Unit) =
        android.widget.ImageView(this).apply {
            setImageResource(icon)
            scaleType = android.widget.ImageView.ScaleType.CENTER
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(90, 90, 220, 255)),
                shape(color), null
            )
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setOnClickListener { action() }
        }

    private fun fontFor(name: String): android.graphics.Typeface {
        val id = when (name) {
            "rajdhani_light" -> R.font.rajdhani_light
            "rajdhani_medium" -> R.font.rajdhani_medium
            "orbitron" -> R.font.orbitron
            "chakra" -> R.font.chakrapetch_light
            "techmono" -> R.font.sharetechmono_regular
            "exo" -> R.font.exo2
            else -> return android.graphics.Typeface.create(name, android.graphics.Typeface.NORMAL)
        }
        return resources.getFont(id)
    }

    private fun spaced(width: Int = -2) =
        LinearLayout.LayoutParams(width, -2).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    /** Once a chat starts, the orb and greeting make room for the messages. */
    private fun updateLayout() {
        if (!::greeting.isInitialized) return
        reactor.visibility = View.GONE
        greeting.visibility = View.GONE
        voiceStatus.visibility = if (space == "HOME" || !idle) View.VISIBLE else View.GONE
    }

    /** Message text, with search sources shown as small tappable cards. */
    private fun addSources(column: LinearLayout, block: String) {
        Regex("(?m)^(?:\\d+\\. (.+?) — |Source: )(https?://\\S+)").findAll(block).forEach { found ->
            val url = found.groupValues[2]
            val host = Uri.parse(url).host.orEmpty().removePrefix("www.")
            val title = found.groupValues[1].ifEmpty { "Open video" }
            column.addView(TextView(this).apply {
                text = "$title\n$host  ↗"
                textSize = 13f
                typeface = currentFont()
                maxLines = 3
                setTextColor(Color.rgb(150, 215, 245))
                background = shape("#0D1B29")
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    private fun renderTabs() {
        if (!::tabs.isInitialized) return
        tabs.removeAllViews()
        val used = Brain.log.map { Brain.agentOf(it) }.toSet()
        (listOf("HOME", "ALL") + Agents.all.map { it.name }.filter { it in used }).forEach { name ->
            tabs.addView(button(name, if (name == space) "#075A91" else "#0D1B29") {
                space = name
                render()
            }.apply {
                textSize = 12f
                minHeight = dp(34)
                setOnLongClickListener {
                    if (name != "HOME") AlertDialog.Builder(this@ChatActivity)
                        .setMessage("Clear the $name chat?")
                        .setPositiveButton("Clear") { _, _ -> Brain.clear(name) }
                        .setNegativeButton("Cancel", null)
                        .show()
                    true
                }
            }, spaced())
        }
    }

    private fun render() {
        updateLayout()
        renderTabs()
        chat.removeAllViews()
        HudBackground.accent = HomePanel.accent(this)
        if (::chatRoot.isInitialized) chatRoot.background?.invalidateSelf()
        if (space == "HOME") {
            chat.addView(HomePanel.build(this) { send(it, null) }, LinearLayout.LayoutParams(-1, -2))
        }
        if (Brain.log.isEmpty()) {
            chat.addView(TextView(this).apply {
                text = "Your personal assistant, ready when you are.\n\nAsk anything or start a voice conversation."
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(139, 165, 187))
                setPadding(dp(28), dp(34), dp(28), dp(34))
                setLineSpacing(dp(5).toFloat(), 1f)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val shown = when (space) {
            "HOME" -> emptyList()
            "ALL" -> Brain.log.toList()
            else -> Brain.log.filter { Brain.agentOf(it) == space }
        }
        shown.forEach { entry ->
            val line = Brain.textOf(entry)
            val mine = line.startsWith("YOU: ")
            val full = line.removePrefix("YOU: ").removePrefix("JARVIS: ")
            val cut = if (mine) -1 else Regex("\n\nSources? ?[(:]").find(full)?.range?.first ?: -1
            val message = if (cut < 0) full else full.substring(0, cut)
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (mine) Gravity.END else Gravity.START
                setPadding(dp(2), dp(7), dp(2), dp(7))
            }
            column.addView(TextView(this).apply {
                text = if (mine) "YOU" else "J.A.R.V.I.S.  ·  ${Brain.agentOf(entry)}"
                textSize = 10f
                letterSpacing = 0.16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(if (mine) Color.rgb(117, 174, 220) else Color.rgb(83, 213, 245))
                setPadding(dp(5), dp(2), dp(5), dp(5))
                gravity = if (mine) Gravity.END else Gravity.START
            })
            column.addView(TextView(this).apply {
                text = message
                textSize = currentFontSize()
                typeface = currentFont()
                setTextColor(Color.rgb(229, 240, 249))
                setTextIsSelectable(true)
                setLineSpacing(dp(3).toFloat(), 1.02f)
                background = GradientDrawable().apply {
                    setColor(if (mine) Color.argb(235, 18, 52, 80) else Color.argb(200, 11, 23, 36))
                    cornerRadius = dp(14).toFloat()
                    setStroke(
                        dp(1),
                        if (mine) Color.rgb(48, 110, 150) else Color.argb(120, 85, 200, 230)
                    )
                }
                setPadding(dp(15), dp(12), dp(15), dp(12))
                maxWidth = (resources.displayMetrics.widthPixels * 0.84f).toInt()
            })
            if (cut >= 0) addSources(column, full.substring(cut))
            chat.addView(column, LinearLayout.LayoutParams(-1, -2))
        }
        scroll.post { if (space == "HOME") scroll.scrollTo(0, 0) else scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

        private fun currentFont(): android.graphics.Typeface {
        val prefs = Brain.prefs(this)
        val name = prefs.getString("jarvis_font", "sans-serif-condensed") ?: "sans-serif-condensed"
        return fontFor(name)
    }

    private fun currentFontSize(): Float =
        Brain.prefs(this).getInt("jarvis_font_size", 17).toFloat()

    private fun showAppearance() {
        val prefs = Brain.prefs(this)
        val names = arrayOf(
            "Rajdhani Light (HUD)",
            "Rajdhani Medium",
            "Orbitron",
            "Chakra Petch",
            "Share Tech Mono",
            "Exo 2",
            "Condensed",
            "Clean Sans-serif",
            "Modern Light",
            "Serif",
            "Monospace",
            "Casual"
        )
        val values = arrayOf(
            "rajdhani_light",
            "rajdhani_medium",
            "orbitron",
            "chakra",
            "techmono",
            "exo",
            "sans-serif-condensed",
            "sans-serif",
            "sans-serif-light",
            "serif",
            "monospace",
            "casual"
        )
        val selected = values.indexOf(
            prefs.getString("jarvis_font", "sans-serif-condensed")
        ).coerceAtLeast(0)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val preview = TextView(this).apply {
            text = "J.A.R.V.I.S.  ·  Hello Sir"
            textSize = currentFontSize()
            typeface = currentFont()
            setTextColor(Color.parseColor("#55DFFF"))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(16))
        }
        box.addView(preview)

        var chosenFont = selected
        val spinner = android.widget.Spinner(this)
        val adapter = android.widget.ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            names
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(selected)
        spinner.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    chosenFont = position
                    preview.typeface = fontFor(values[position])
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }
        box.addView(spinner, spaced())

        val sizeLabel = TextView(this).apply {
            text = "Font size: ${prefs.getInt("jarvis_font_size", 17)}"
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(0, dp(12), 0, dp(5))
        }
        box.addView(sizeLabel)

        val slider = android.widget.SeekBar(this).apply {
            max = 18
            progress = (prefs.getInt("jarvis_font_size", 17) - 12).coerceIn(0, 18)
            setOnSeekBarChangeListener(
                object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        seekBar: android.widget.SeekBar?,
                        value: Int,
                        fromUser: Boolean
                    ) {
                        val size = value + 12
                        sizeLabel.text = "Font size: $size"
                        preview.textSize = size.toFloat()
                    }

                    override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
                }
            )
        }
        box.addView(slider)

        AlertDialog.Builder(this)
            .setTitle("JARVIS appearance")
            .setView(box)
            .setPositiveButton("Apply") { _, _ ->
                prefs.edit()
                    .putString("jarvis_font", values[chosenFont])
                    .putInt("jarvis_font_size", slider.progress + 12)
                    .apply()

                render()
                input.textSize = currentFontSize()
                input.typeface = currentFont()
                greeting.textSize = currentFontSize() + 2
                greeting.typeface = currentFont()
                titleView.typeface = fontFor(values[chosenFont])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    private fun showMemories() {
        val saved = Memory.get(this).all()
        if (saved.isEmpty()) {
            Toast.makeText(this, "No saved memories yet.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Tap a memory to delete it")
            .setItems(saved.map { it.second }.toTypedArray()) { _, i ->
                AlertDialog.Builder(this)
                    .setMessage("Delete: ${saved[i].second}?")
                    .setPositiveButton("Delete") { _, _ -> Memory.get(this).delete(listOf(saved[i].first)) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun backup() {
        val list = org.json.JSONArray(Memory.get(this).all().reversed().map { it.second })
        val ok = Extras.download(this, "jarvis-memories-${System.currentTimeMillis()}.json", "application/json") {
            it.write(list.toString().toByteArray())
        }
        val message = if (ok) "Saved to Downloads. Restore with Settings, Import memories." else "Backup failed."
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showCrash() {
        val report = Brain.prefs(this).getString("crash", null) ?: return
        AlertDialog.Builder(this)
            .setTitle("JARVIS crashed last time")
            .setMessage(report.take(900))
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
                Brain.prefs(this).edit().remove("crash").apply()
            }
            .setNegativeButton("Close") { _, _ -> Brain.prefs(this).edit().remove("crash").apply() }
            .show()
    }

    /** First run: ask for the key that everything depends on. */
    private fun firstRun() {
        if (!Brain.prefs(this).getString("gemini", "").isNullOrBlank()) return
        AlertDialog.Builder(this)
            .setTitle("Welcome, Sir")
            .setMessage("Add your Gemini API key (and a Tavily key for web search and music).")
            .setPositiveButton("Add keys") { _, _ -> showSettings() }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun showActivity() {
        val lines = Brain.activity(this)
        AlertDialog.Builder(this)
            .setTitle("Activity")
            .setMessage(if (lines.isEmpty()) "Nothing yet." else lines.joinToString("\n\n"))
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showVoiceLock() {
        val on = SpeakerId.enabled(this)
        val strict = SpeakerId.threshold(this) > 0.5f
        val options = mutableListOf("Record my voice")
        if (on) {
            options.add(if (strict) "Make it less strict" else "Make it stricter")
            options.add("Turn voice lock off")
        }
        AlertDialog.Builder(this)
            .setTitle("Voice lock: " + if (on) "ON" else "OFF")
            .setItems(options.toTypedArray()) { _, choice ->
                when (options[choice]) {
                    "Record my voice" -> {
                        // Free the microphone while recording
                        sendVoiceAction(WakeWordService.ACTION_STOP)
                        VoiceEnrol.start(this) { startVoice(null) }
                    }
                    "Turn voice lock off" -> SpeakerId.save(this, emptyList())
                    else -> Brain.prefs(this).edit()
                        .putFloat("voice_threshold", if (strict) 0.45f else 0.55f).apply()
                }
            }
            .show()
    }

    private fun showVoices() {
        val voices = Voices.list(tts)
        val who = listOf(Voices.MAIN) + Agents.all.map { it.name }
        val choices = listOf("Automatic") + voices.map { Voices.label(it) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        fun spinner(items: List<String>) = android.widget.Spinner(this).also {
            it.adapter = android.widget.ArrayAdapter(
                this, android.R.layout.simple_spinner_dropdown_item, items
            )
            box.addView(it, spaced(-1))
        }
        fun slider(title: String): android.widget.SeekBar {
            box.addView(TextView(this).apply { text = title })
            return android.widget.SeekBar(this).also {
                it.max = 100
                box.addView(it, spaced(-1))
            }
        }
        val agent = spinner(who)
        val voice = spinner(choices)
        val pitch = slider("Pitch (lower sounds deeper)")
        val speed = slider("Speed")
        fun selected() = who[agent.selectedItemPosition]
        fun value(bar: android.widget.SeekBar) = 0.5f + bar.progress / 100f
        fun show(name: String) {
            val saved = Brain.prefs(this).getString("voice_$name", null)
            voice.setSelection(voices.indexOfFirst { it.name == saved } + 1)
            pitch.progress = ((Voices.pitch(this, name) - 0.5f) * 100).toInt()
            speed.progress = ((Voices.speed(this, name) - 0.5f) * 100).toInt()
        }
        fun save() {
            val name = selected()
            val edit = Brain.prefs(this).edit()
                .putFloat("pitch_$name", value(pitch))
                .putFloat("speed_$name", value(speed))
            val index = voice.selectedItemPosition - 1
            if (index >= 0) edit.putString("voice_$name", voices[index].name)
            else edit.remove("voice_$name")
            edit.apply()
        }
        agent.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long
            ) = show(who[position])

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        box.addView(TextView(this).apply {
            text = "${voices.size} English and Hindi voices installed"
        })
        box.addView(Button(this).apply {
            text = "Get more voices"
            setOnClickListener {
                runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            }
        })
        box.addView(Button(this).apply {
            text = "Save and test"
            setOnClickListener {
                save()
                val name = selected()
                Voices.apply(this@ChatActivity, tts, if (name == Voices.MAIN) "CORE" else name)
                tts?.speak(
                    "At your service, Sir. All systems are ready.",
                    TextToSpeech.QUEUE_FLUSH, null, "test"
                )
            }
        })
        AlertDialog.Builder(this)
            .setTitle("Voices")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showMenu() {
        val popup = android.widget.PopupWindow(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(14), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 18, 30))
                cornerRadii = floatArrayOf(0f, 0f, dp(22).toFloat(), dp(22).toFloat(),
                    dp(22).toFloat(), dp(22).toFloat(), 0f, 0f)
                setStroke(dp(1), Color.rgb(34, 73, 98))
            }
        }
        panel.addView(TextView(this).apply {
            text = "J.A.R.V.I.S."
            textSize = 21f
            letterSpacing = 0.15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(112, 224, 255))
        })
        panel.addView(TextView(this).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 9f
            letterSpacing = 0.18f
            setTextColor(Color.rgb(112, 143, 166))
            setPadding(0, dp(4), 0, dp(22))
        })

        fun section(label: String) {
            panel.addView(TextView(this).apply {
                text = label.uppercase()
                textSize = 10f
                letterSpacing = 0.14f
                setTextColor(Color.rgb(80, 155, 187))
                setPadding(dp(8), dp(13), dp(8), dp(7))
            })
        }
        fun item(icon: String, label: String, detail: String = "", action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(11), dp(8), dp(11))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(13, 29, 44))
                    cornerRadius = dp(13).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { popup.dismiss(); action() }
            }
            row.addView(TextView(this).apply {
                text = icon
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(96, 213, 246))
            }, LinearLayout.LayoutParams(dp(36), dp(38)))
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }
            labels.addView(TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.rgb(226, 239, 249))
            })
            if (detail.isNotBlank()) labels.addView(TextView(this).apply {
                text = detail
                textSize = 10f
                setTextColor(Color.rgb(119, 148, 169))
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(6)
            })
        }

        section("Workspace")
        item("＋", "New conversation", "Start with a clean chat") {
            space = "HOME"
            Brain.clear("ALL")
        }
        item("◈", "Memory", "What JARVIS remembers") { send("Show my saved memories.", null) }
        item("⌕", "Research", "Search and verify information") { showAgents("SCOUT") }
        item("▣", "Phone tools", "Available Android actions") { showAgents("DEVICE") }
        item("⬡", "Agents", "Abilities and system check") { showAgents() }
        section("Personalization")
        item("♪", "Voices", "Main voice and a voice per agent") { showVoices() }
        item("◉", "Voice lock", "Answer only to my voice") { showVoiceLock() }
        item("⬢", "Knowledge graph", "Companies, people and filings") {
            startActivity(Intent(this, GraphActivity::class.java))
        }
        item("◈", "Command HUD", "All screens in one place") {
            startActivity(Intent(this, HudActivity::class.java))
        }
        item("✺", "The Vortex", "Autopilot command centre") {
            startActivity(Intent(this, VortexActivity::class.java))
        }
        item("◈", "Financial Intelligence", "SEC filings, insiders & graph") {
            startActivity(Intent(this, FinanceActivity::class.java))
        }
        item("◎", "Autonomous tasks", "Plan, work, review, approve") {
            startActivity(Intent(this, MissionsActivity::class.java))
        }
        item("⚡", "Background check", "Keep replying inside other apps") { send("background check", null) }
        item("✓", "Tasks", "Your task list") { send("show tasks", null) }
        item("✎", "Memory manager", "View and delete memories") { showMemories() }
        item("⇩", "Backup memories", "Save a copy to Downloads") { backup() }
        item("≡", "Activity", "Which agent and model answered") { showActivity() }
        item("Aa", "Appearance", "Fonts and text size") { showAppearance() }
        item("⚙", "Settings", "AI keys, model and app options") { showSettings() }

        popup.contentView = panel
        popup.width = minOf(dp(320), (resources.displayMetrics.widthPixels * 0.86f).toInt())
        popup.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT
        popup.isFocusable = true
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        popup.elevation = dp(24).toFloat()
        popup.animationStyle = android.R.style.Animation_Activity
        popup.showAtLocation(chatRoot, Gravity.START or Gravity.TOP, 0, 0)
    }

        private fun runStartupDiagnostics() {
        voiceStatus.text = "◉  RUNNING STARTUP DIAGNOSTICS…"
        voiceStatus.postDelayed({
            val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val key = Brain.prefs(this).getString("gemini", "").orEmpty().isNotBlank()
            val checks = mutableListOf("APP CORE: READY")
            checks.add(if (mic) "MICROPHONE: READY" else "MICROPHONE: PERMISSION NEEDED")
            checks.add(if (key) "AI CONFIGURATION: PRESENT" else "AI CONFIGURATION: API KEY NEEDED")
            val ready = mic && key
            voiceStatus.text = if (ready) {
                "●  SYSTEM ONLINE  ·  CORE CHECKS PASSED"
            } else {
                "⚠  SYSTEM READY WITH WARNINGS"
            }
            Toast.makeText(this, checks.joinToString("\n"), Toast.LENGTH_LONG).show()
        }, 700)
    }

    private var agentHub: AgentHub? = null

    private var radial: RadialMenu? = null
    private var describeNext = false

    /** Camera or file picker requested by voice. */
    private var stoppedAt = 0L

    private fun autoListen() = Brain.prefs(this).getBoolean("auto_listen", true)

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
    }

    override fun onRestart() {
        super.onRestart()
        // Coming back after a while counts as opening the app
        if (autoListen() && System.currentTimeMillis() - stoppedAt > 30000 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) startVoice(WakeWordService.ACTION_TALK)
    }

    private fun runAction(source: Intent?) {
        if (source?.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val stream = source.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            val shared = source.getStringExtra(Intent.EXTRA_TEXT)
            source.action = null
            // Only accept content links, never a path into the app's own files
            if (stream != null && stream.scheme == "content") attachInBackground(stream)
            else if (shared != null) attach(Attachment("shared text", "text/plain", null, shared.take(20000)))
            return
        }
        val action = source?.getStringExtra("action") ?: return
        source.removeExtra("action")
        if (action == "@camera") {
            describeNext = true
            takePhoto()
        } else if (action == "@file") pickFile()
        else if (action == "@vortex") startActivity(Intent(this, VortexActivity::class.java))
        else if (action == "@hud") startActivity(Intent(this, HudActivity::class.java))
        else if (action == "@missions") startActivity(Intent(this, MissionsActivity::class.java))
        else if (action == "@model") {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            @Suppress("DEPRECATION")
            startActivityForResult(pick, 6)
        } else if (action == "@folder") {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 5)
        } else if (action.startsWith("@doc:")) {
            val uri = Uri.parse(action.removePrefix("@doc:"))
            // Only files inside the folder the user shared
            val folder = Brain.prefs(this).getString("folder", null)
            if (folder != null && uri.scheme == "content" && uri.toString().startsWith("$folder/")) {
                attachInBackground(uri)
            }
        }
        else if (action == "@talk") window.decorView.post { startVoice(WakeWordService.ACTION_TALK) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        runAction(intent)
    }

    private fun showAgents(start: String = "CORE") {
        if (agentHub?.isShowing == true) return
        agentHub = AgentHub(this, start) {
            when (it) {
                "@camera" -> takePhoto()
                "@file" -> pickFile()
                else -> send(it, null)
            }
        }.also { dialog -> dialog.show() }
    }

    private fun showRadial() {
        if (radial?.isShowing == true) return
        radial = RadialMenu(this) { showAgents(it) }.also { it.show() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Brain.load(applicationContext)
        photoUri = savedInstanceState?.getString("photo")?.let { Uri.parse(it) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = HudBackground(resources.displayMetrics.density)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
                )
                view.setPadding(dp(12), bars.top + dp(8), dp(12), bars.bottom + dp(8))
                insets
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuButton = iconButton(R.drawable.ic_menu, "#102A3B") { showMenu() }
        titleView = TextView(this).apply {
            text = "J.A.R.V.I.S."
            textSize = 23f
            typeface = currentFont()
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#BCEBFF"))
        }
        val settingsButton = iconButton(R.drawable.ic_settings, "#102A3B") { showSettings() }
        titleView.setOnClickListener { showRadial() }
        header.addView(menuButton, LinearLayout.LayoutParams(dp(52), dp(48)))
        header.addView(titleView, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(settingsButton, LinearLayout.LayoutParams(dp(52), dp(48)))
        root.addView(header)
        tabs = LinearLayout(this)
        root.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        })

        reactor = OrbView(this)
        reactor.setOnClickListener {
            // While JARVIS is talking, a tap stops the speech
            if (tts?.isSpeaking == true || Providers.speaking) { tts?.stop(); Providers.stop() } else showRadial()
        }
        reactor.setOnLongClickListener {
            showAgents()
            true
        }
        root.addView(reactor, LinearLayout.LayoutParams(-1, dp(110)).apply {
            topMargin = dp(4)
        })

        voiceStatus = TextView(this).apply {
            text = "◉  STARTING JARVIS…"
            textSize = 13f
            letterSpacing = 0.08f
            typeface = currentFont()
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#7FE3F5"))
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = shape("#0A1622")
        }
        voiceStatus.minHeight = dp(48)
        root.addView(voiceStatus, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            bottomMargin = dp(12)
        })

        greeting = TextView(this).apply {
            text = "Hello Sir,\nHow can I help you today?"
            textSize = currentFontSize() + 2
            typeface = currentFont()
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#D8EDFF"))
            setPadding(dp(12), dp(16), dp(12), dp(16))
        }
        root.addView(greeting)

        chat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(chat)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fileLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#55DFFF"))
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { attach(null) }
        }

        input = EditText(this).apply {
            hint = "Ask JARVIS…"
            textSize = currentFontSize()
            typeface = currentFont()
            maxLines = 4
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#7895AC"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(13, 27, 41))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.rgb(35, 73, 96))
            }
        }

        val bar = LinearLayout(this).apply {
            gravity = Gravity.BOTTOM
            isBaselineAligned = false
            addView(iconButton(R.drawable.ic_add, "#102A3B") { chooseAttachment() }, spaced())
            addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconButton(R.drawable.ic_mic, "#102A3B") {
                pendingVoiceUi = true
                startVoice(WakeWordService.ACTION_TALK)
            }, spaced())
            addView(iconButton(R.drawable.ic_send, "#075A91") {
                val typed = input.text.toString().trim()
                val file = attachment
                if (typed.isNotEmpty() || file != null) {
                    input.setText("")
                    attach(null)
                    send(typed.ifEmpty { "Describe this file." }, file)
                }
            }, spaced())
        }

        root.addView(fileLabel)
        root.addView(bar)
        chatRoot = root
        setContentView(chatRoot)

        tts = TextToSpeech(this) { }
        BootExperience.show(this, tts)
        firstRun()
        showCrash()
        if (savedInstanceState == null) runAction(intent)

        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        wanted.add(Manifest.permission.READ_CONTACTS)
        wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = wanted.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            val opened = savedInstanceState == null && intent.action == Intent.ACTION_MAIN
            startVoice(if (opened && autoListen()) WakeWordService.ACTION_TALK else null)
        }
        else requestPermissions(missing.toTypedArray(), 1)
    }

    private fun attach(file: Attachment?) {
        attachment = file
        fileLabel.text = if (file == null) "" else "📎 ${file.name}   ✕"
        fileLabel.visibility = if (file == null) View.GONE else View.VISIBLE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photoUri?.let { outState.putString("photo", it.toString()) }
    }

    private fun chooseAttachment() {
        AlertDialog.Builder(this)
            .setItems(arrayOf("Take a photo", "Choose a file")) { _, choice ->
                if (choice == 0) takePhoto() else pickFile()
            }
            .show()
    }

    private fun takePhoto() {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "Camera needs Android 10 or later.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "jarvis-${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            photoUri = uri
            startActivityForResult(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),
                4
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open the camera.", Toast.LENGTH_LONG).show()
        }
    }

    /** Shrinks large pictures so they upload quickly, keeping them upright. */
    private fun shrink(uri: Uri): ByteArray {
        val source = ImageDecoder.createSource(contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 1600) {
                decoder.setTargetSize(
                    info.size.width * 1600 / largest, info.size.height * 1600 / largest
                )
            }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    private fun attachInBackground(uri: Uri) {
        // Cloud files and photos can be slow to read
        Thread {
            val result = runCatching { readFile(uri) }
            runOnUiThread {
                result.onSuccess {
                    if (describeNext) {
                        describeNext = false
                        send("Describe this photo.", it)
                    } else attach(it)
                }.onFailure {
                    Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun pickFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        startActivityForResult(pick, 3)
    }

    /** Reads an image, PDF or text file of up to 4 MB. Throws with a readable reason. */
    private fun readFile(uri: Uri): Attachment {
        var name = "file"

        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
            }
        }

        val mime = contentResolver.getType(uri)
            ?: "application/octet-stream"

        val stored = JarvisFileVault.stage(
            applicationContext,
            uri,
            name
        )

        val staged = stored.file

        if (JarvisFileVault.isText(mime, name)) {
            val preview = JarvisFileVault.textPreview(staged)

            val note = if (
                stored.size > preview.toByteArray(Charsets.UTF_8).size
            ) {
                "\n\n[Preview only. The complete original is stored locally. " +
                    "AI context limits may prevent analysing the entire file.]"
            } else ""

            return Attachment(
                name,
                mime,
                null,
                preview + note,
                staged.absolutePath,
                stored.size
            )
        }

        if (
            (mime.startsWith("image/") || mime == "application/pdf") &&
            stored.size <= 4L * 1024L * 1024L
        ) {
            val payload = if (
                mime.startsWith("image/") &&
                android.os.Build.VERSION.SDK_INT >= 28
            ) {
                Base64.encodeToString(
                    shrink(uri),
                    Base64.NO_WRAP
                )
            } else {
                Base64.encodeToString(
                    staged.readBytes(),
                    Base64.NO_WRAP
                )
            }

            return Attachment(
                name,
                mime,
                payload,
                null,
                staged.absolutePath,
                stored.size
            )
        }

        val detail =
            "The complete file is stored in JARVIS File Vault. " +
            "Name: $name. Type: $mime. Size: ${stored.size} bytes. " +
            "SHA-256: ${stored.sha256}. " +
            "The current AI upload integration cannot analyse this large " +
            "binary file yet."

        return Attachment(
            name,
            mime,
            null,
            detail,
            staged.absolutePath,
            stored.size
        )
    }

    private fun send(message: String, file: Attachment?) {
        tts?.stop()
        Providers.stop()
        reactor.setMode(WakeWordService.STATE_THINKING)
        Thread {
            val answer = Brain.reply(applicationContext, message, file)
            runOnUiThread {
                reactor.setMode(WakeWordService.STATE_STANDBY)
                if (!isDestroyed) Voices.apply(this, tts, Brain.agent.name)
                if (!isDestroyed) {
                    val phone = { tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, Brain.speechParams(this), "chat"); Unit }
                    if (Providers.voiceReady(this)) Providers.speak(this, answer, {}, phone) else phone()
                }
            }
        }.start()
    }

    private fun showVoiceMode() {
        if (!::chatRoot.isInitialized || isFinishing || isDestroyed) return

        if (!::voiceModeView.isInitialized) {
            voiceModeView = VoiceModeView(
                this,
                onInterrupt = {
                    sendVoiceAction(WakeWordService.ACTION_INTERRUPT)
                },
                onEnd = {
                    sendVoiceAction(WakeWordService.ACTION_STANDBY)
                    showChatMode()
                }
            )
        }

        if (!voiceUiVisible) {
            voiceUiVisible = true
            setContentView(voiceModeView)
            fadeIn(voiceModeView)
        }
    }

    private fun showChatMode() {
        if (!::chatRoot.isInitialized || isFinishing || isDestroyed) return
        voiceUiVisible = false
        setContentView(chatRoot)
        fadeIn(chatRoot)
    }

    private fun fadeIn(view: View) {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(220).start()
    }

    private fun sendVoiceAction(action: String) {
        try {
            startForegroundService(
                Intent(this, WakeWordService::class.java).setAction(action)
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Voice control failed: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun startVoice(action: String?) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        tts?.stop()
        Providers.stop()
        startForegroundService(Intent(this, WakeWordService::class.java).setAction(action))
        if (action == WakeWordService.ACTION_TALK) {
            pendingVoiceUi = false
            showVoiceMode()
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            if (pendingVoiceUi) {
                startVoice(WakeWordService.ACTION_TALK)
            } else {
                startVoice(null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        JarvisStorageGuardian.onAppVisible(this)
        visible = true

        val filter = IntentFilter(WakeWordService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                voiceStatusReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(voiceStatusReceiver, filter)
        }

        Brain.onChange = { render() }
        Brain.onChange?.invoke()
        Brain.onRoute = {
            space = Brain.agent.name
            render()
        }
        Brain.onAgent = {
            reactor.tint = Brain.agent.color
            if (::voiceModeView.isInitialized && voiceUiVisible) voiceModeView.showAgent()
        }
    }

    override fun onPause() {
        visible = false
        Brain.onChange = null
        Brain.onAgent = null
        Brain.onRoute = null

        try {
            unregisterReceiver(voiceStatusReceiver)
        } catch (_: Exception) {
        }

        super.onPause()
    }

    private fun showSettings() {
        val prefs = Brain.prefs(this)
        fun field(label: String, value: String?, secret: Boolean) = EditText(this).apply {
            hint = label
            textSize = 14f
            setTextColor(Color.rgb(232, 243, 250))
            setHintTextColor(Color.rgb(119, 148, 169))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(14, 30, 45))
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), Color.rgb(38, 77, 99))
            }
            if (secret) inputType =
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(value)
        }
        val gemini = field("Gemini API key", prefs.getString("gemini", ""), true)
        val tavily = field("Tavily API key", prefs.getString("tavily", ""), true)
        val model = field("Fast model", prefs.getString("model", "gemini-3.5-flash-lite"), false)
        val smart = field("Strong model", prefs.getString("smart_model", "gemini-3.8-flash"), false)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            addView(gemini)
            addView(tavily)
            addView(model)
            addView(smart)
            addView(Button(this@ChatActivity).apply {
                text = "Import memories"
                setOnClickListener {
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                    startActivityForResult(pick, 2)
                }
            })
            addView(Button(this@ChatActivity).apply {
                val on = prefs.getBoolean("talk_over", true)
                text = "Talk-over interrupt (experimental): " + if (on) "ON" else "OFF"
                setOnClickListener {
                    val next = !prefs.getBoolean("talk_over", true)
                    prefs.edit().putBoolean("talk_over", next).apply()
                    text = "Talk-over interrupt (experimental): " + if (next) "ON" else "OFF"
                }
            })
            addView(Button(this@ChatActivity).apply {
                text = "Keep listening when app is closed"
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            })
            addView(Button(this@ChatActivity).apply {
                text = "Allow full-screen reminder alerts"
                setOnClickListener { CallActivity.request(this@ChatActivity) }
            })
            addView(Button(this@ChatActivity).apply {
                text = "Allow opening apps in background"
                setOnClickListener {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("gemini", gemini.text.toString().trim())
                    .putString("tavily", tavily.text.toString().trim())
                    .putString("model", model.text.toString().trim())
                    .putString("smart_model", smart.text.toString().trim())
                    .apply()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val file = data?.data
        if (requestCode == 4) {
            val photo = photoUri ?: return
            photoUri = null
            if (resultCode == RESULT_OK) attachInBackground(photo)
            else {
                describeNext = false
                contentResolver.delete(photo, null, null) // remove the empty entry
            }
            return
        }
        if (requestCode == 6) {
            if (resultCode == RESULT_OK && file != null) {
                Toast.makeText(this, "Importing. Keep JARVIS open for a few minutes.", Toast.LENGTH_LONG).show()
                Thread {
                    val message = Offline.install(applicationContext, file)
                    runOnUiThread { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
                }.start()
            }
            return
        }
        if (requestCode == 5) {
            if (resultCode == RESULT_OK && file != null) {
                contentResolver.takePersistableUriPermission(file, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                Brain.prefs(this).edit().putString("folder", file.toString()).apply()
                Toast.makeText(this, "Folder shared. Say: list files.", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == 3 && resultCode == RESULT_OK && file != null) {
            attachInBackground(file)
            return
        }
        if (requestCode != 2 || resultCode != RESULT_OK || file == null) return
        val message = try {
            val json = contentResolver.openInputStream(file)!!.bufferedReader().use { it.readText() }
            "Imported ${Memory.get(this).importJson(json)} memories."
        } catch (e: Exception) {
            "Could not import that file."
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        agentHub?.dismiss()
        radial?.dismiss()
        tts?.shutdown()
        super.onDestroy()
    }
}
