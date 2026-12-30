package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Phase 6: first-time setup for the AI keys and permissions. Also reachable later from the menu. */
class SetupActivity : Activity() {

    companion object {
        /** True until the user has finished setup once. */
        fun needed(context: Context) = !Brain.prefs(context).getBoolean("setup_done", false) &&
            Keys.ready(context).isEmpty()

        private const val INK = 0xFF0B1118.toInt()
        private const val CARD = 0xFF141D27.toInt()
        private const val LINE = 0xFF263341.toInt()
        private const val GLOW = 0xFF4FD8FF.toInt()
        private const val GOOD = 0xFF5BE49B.toInt()
        private const val SOFT = 0xFF93A4B5.toInt()
    }

    private class Access(
        val title: String,
        val why: String,
        val required: Boolean,
        val granted: () -> Boolean,
        val ask: () -> Unit
    )

    private lateinit var gemini: EditText
    private lateinit var tavily: EditText
    private lateinit var list: LinearLayout
    private lateinit var finish: Button
    private val access = mutableListOf<Access>()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun has(vararg names: String) =
        names.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun runtime(title: String, why: String, required: Boolean, vararg names: String) =
        Access(title, why, required, { has(*names) }) {
            // After two refusals Android stops showing the question, so open the app's settings
            val blocked = names.any { !has(it) && !shouldShowRequestPermissionRationale(it) } &&
                Brain.prefs(this).getBoolean("asked_$title", false)
            if (blocked) settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            else {
                Brain.prefs(this).edit().putBoolean("asked_$title", true).apply()
                requestPermissions(names, 1)
            }
        }

    private fun settings(action: String) {
        val own = Intent(action, Uri.parse("package:$packageName"))
        runCatching { startActivity(own) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = INK
        window.navigationBarColor = INK

        access += runtime("Microphone", "To hear \"Hey Jarvis\" and your questions", true,
            Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) {
            access += runtime("Notifications", "For reminders and the morning briefing", false,
                Manifest.permission.POST_NOTIFICATIONS)
        }
        access += runtime("Contacts", "To call or message people by name", false,
            Manifest.permission.READ_CONTACTS)
        access += runtime("Phone calls", "To start a call after you say yes", false,
            Manifest.permission.CALL_PHONE)
        access += runtime("Text messages", "To send a text after you say yes", false,
            Manifest.permission.SEND_SMS)
        access += runtime("Calendar", "To read your day and add events", false,
            Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        access += Access("Display over other apps", "To open maps or a call when JARVIS is in the background",
            false, { Settings.canDrawOverlays(this) }) { settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }
        access += Access("Run without battery limits", "So listening and reminders are not stopped", false, {
            getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        }) { settings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) }

        val prefs = Brain.prefs(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(36), dp(22), dp(28))
        }
        page.addView(label("J.A.R.V.I.S", 13f, GLOW).apply { letterSpacing = 0.3f })
        page.addView(label("Let's get you set up", 28f, Color.WHITE).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, dp(6))
        })
        page.addView(label("Two short steps. You can change everything later in Settings.", 15f, SOFT))

        page.addView(heading("1  ·  AI keys"))
        gemini = field("Gemini API key", Keys.get(this, "gemini"))
        tavily = field("Tavily API key (optional, for web search)", Keys.get(this, "tavily"))
        page.addView(gemini)
        page.addView(tavily)
        page.addView(label("Use Groq or OpenRouter instead", 14f, GLOW).apply {
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { startActivity(Intent(this@SetupActivity, KeysActivity::class.java)) }
        })
        page.addView(link("Get a free Gemini key", "https://aistudio.google.com/apikey"))
        page.addView(link("Get a free Tavily key", "https://app.tavily.com"))
        page.addView(label("Keys stay on this phone and are only sent to Google and Tavily.", 13f, SOFT)
            .apply { setPadding(0, dp(8), 0, 0) })

        page.addView(heading("2  ·  Permissions"))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(list)

        finish = Button(this).apply {
            text = "Finish setup"
            isAllCaps = false
            textSize = 16f
            setTextColor(INK)
            background = shape(GLOW, GLOW)
            setOnClickListener { done() }
        }
        page.addView(finish, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
            .apply { topMargin = dp(28) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(INK)
            isFillViewport = true
            addView(page)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) = refresh()

    private fun refresh() {
        list.removeAllViews()
        access.forEach { item ->
            val granted = item.granted()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = shape(CARD, if (granted) CARD else LINE)
                setPadding(dp(14), dp(12), dp(10), dp(12))
            }
            val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            words.addView(label(item.title + if (item.required) "  (required)" else "", 16f, Color.WHITE))
            words.addView(label(item.why, 13f, SOFT))
            row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (granted) {
                row.addView(label("✓  On", 14f, GOOD).apply { setPadding(dp(10), 0, dp(8), 0) })
            } else {
                row.addView(Button(this).apply {
                    text = "Allow"
                    isAllCaps = false
                    setTextColor(GLOW)
                    background = shape(Color.TRANSPARENT, GLOW)
                    minHeight = dp(48)
                    minimumHeight = dp(48)
                    setOnClickListener { item.ask() }
                })
            }
            list.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }
    }

    private fun done() {
        val key = gemini.text.toString().trim()
        if (key.isEmpty()) {
            gemini.error = "JARVIS cannot answer without this key"
            gemini.requestFocus()
            return
        }
        val missing = access.firstOrNull { it.required && !it.granted() }
        if (missing != null) {
            Toast.makeText(this, "${missing.title} is needed. Tap Allow.", Toast.LENGTH_LONG).show()
            return
        }
        if (!Keys.set(this, "gemini", key) || !Keys.set(this, "tavily", tavily.text.toString())) {
            Toast.makeText(this, "A key could not be saved securely. Try again.", Toast.LENGTH_LONG).show()
            return
        }
        Brain.prefs(this).edit()
            .putBoolean("setup_done", true)
            .apply()
        Schedule.arm(this)
        startActivity(Intent(this, HudActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    private fun label(words: String, size: Float, color: Int) = TextView(this).apply {
        text = words
        textSize = size
        setTextColor(color)
    }

    private fun heading(words: String) = label(words, 13f, GLOW).apply {
        letterSpacing = 0.12f
        setPadding(0, dp(30), 0, dp(6))
    }

    private fun field(hintText: String, value: String?) = EditText(this).apply {
        hint = hintText
        setText(value.orEmpty())
        setTextColor(Color.WHITE)
        setHintTextColor(SOFT)
        textSize = 15f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        background = shape(CARD, LINE)
        setPadding(dp(14), dp(14), dp(14), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun link(words: String, address: String) = label("$words  ›", 15f, GLOW).apply {
        setPadding(0, dp(14), 0, dp(4))
        minHeight = dp(44)
        gravity = Gravity.CENTER_VERTICAL
        setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) }
        }
    }

    private fun shape(fill: Int, edge: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(14).toFloat()
        setStroke(dp(1), edge)
    }
}
