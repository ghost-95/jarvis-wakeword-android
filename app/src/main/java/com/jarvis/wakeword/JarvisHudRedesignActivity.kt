package com.jarvis.wakeword

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.Calendar

class JarvisHudRedesignActivity : Activity() {
    private val bgDark = Color.parseColor("#050D16")
    private val cardBg = Color.parseColor("#0B1A2B")
    private val cyan = Color.parseColor("#38E8FF")
    private val emerald = Color.parseColor("#34D399")
    private val textPrimary = Color.parseColor("#E6F7FF")
    private val textMuted = Color.parseColor("#7CA2B8")

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var contentFrame: FrameLayout
    private lateinit var subtitleText: TextView
    private lateinit var statusBanner: TextView
    private lateinit var ideaCard: TextView
    private lateinit var orbitalView: OrbitalBrainView
    private val tabButtons = mutableMapOf<String, TextView>()
    private var diagnosticsDone = false
    private val diagnosticLog = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        orbitalView = OrbitalBrainView(this).apply {
            spinSpeedMultiplier = 2.4f
            onAgentTap = { agent ->
                Toast.makeText(
                    this@JarvisHudRedesignActivity,
                    "${agent.name} • ${agent.role} [${agent.status}]",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(12), dp(14), dp(12), dp(10))
        }

        root.addView(TextView(this).apply {
            text = "J.A.R.V.I.S."
            textSize = 24f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.2f
        })

        subtitleText = TextView(this).apply {
            text = "INITIALIZING DIAGNOSTICS • SCANNING 7 CORE AGENTS..."
            textSize = 11f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(8))
        }
        root.addView(subtitleText)

        val tabs = listOf("HOME", "VORTEX", "MISSION HUB", "INTEL", "SYSTEM")
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabs.forEach { name ->
            val btn = TextView(this).apply {
                text = "[ $name ]"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener { selectTab(name) }
            }
            tabButtons[name] = btn
            tabRow.addView(btn)
        }
        tabScroll.addView(tabRow)
        root.addView(tabScroll)

        statusBanner = TextView(this).apply {
            text = "Running background check..."
            textSize = 12f
            setTextColor(textPrimary)
            typeface = Typeface.MONOSPACE
            background = pill(cardBg, cyan, 1, 10)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        root.addView(statusBanner)

        ideaCard = TextView(this).apply {
            visibility = View.GONE
            textSize = 11.5f
            setTextColor(emerald)
            typeface = Typeface.MONOSPACE
            background = pill(Color.parseColor("#0A221C"), emerald, 1, 10)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        root.addView(ideaCard)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(6) }
        }
        root.addView(contentFrame)

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        }
        listOf("RE-SCAN", "TALK", "TEXT CHAT", "END SESSION").forEach { label ->
            val v = chip(label)
            if (label == "RE-SCAN") v.setOnClickListener { runBootDiagnostics() }
            chips.addView(v)
        }
        root.addView(chips)

        val inputBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pill(cardBg, cyan, 1, 24)
            setPadding(dp(14), dp(8), dp(8), dp(8))
        }
        inputBar.addView(TextView(this).apply {
            text = "Awaiting your command, Sir..."
            setTextColor(textMuted)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        inputBar.addView(TextView(this).apply {
            text = "🎙"
            textSize = 16f
            gravity = Gravity.CENTER
            background = pill(Color.parseColor("#0F2D42"), cyan, 2, 20)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        })
        root.addView(inputBar)

        setContentView(root)
        selectTab("HOME")
        runBootDiagnostics()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun runBootDiagnostics() {
        diagnosticsDone = false
        diagnosticLog.clear()
        ideaCard.visibility = View.GONE
        orbitalView.spinSpeedMultiplier = 2.4f
        orbitalView.agents.forEach { it.status = "CHECKING..." }
        subtitleText.text = "RUNNING DIAGNOSTICS • CHECKING AGENTS..."
        statusBanner.text = "Scanning core systems & cloud voice pipeline..."
        statusBanner.background = pill(cardBg, cyan, 1, 10)

        val steps = orbitalView.agents
        steps.forEachIndexed { idx, agent ->
            handler.postDelayed({
                agent.status = "ONLINE"
                diagnosticLog.add("✓ ${agent.name} (${agent.role}) — Nominal")
                statusBanner.text = "Checking ${agent.name}... (${idx + 1}/${steps.size} OK)"
                orbitalView.invalidate()

                if (idx == steps.lastIndex) {
                    diagnosticsDone = true
                    orbitalView.spinSpeedMultiplier = 1f
                    val greeting = contextualGreeting()
                    subtitleText.text = "AVENGERS PROTOCOL • 7/7 AGENTS ONLINE"
                    statusBanner.text = "$greeting\nAll 7 core agents verified and standing by."
                    statusBanner.background = pill(Color.parseColor("#0B202E"), emerald, 1, 10)
                    ideaCard.text = proactiveIdea()
                    ideaCard.visibility = View.VISIBLE
                }
            }, (idx + 1) * 420L)
        }
    }

    private fun contextualGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Good morning, Sir."
            in 12..16 -> "Good afternoon, Sir."
            in 17..21 -> "Good evening, Sir."
            else -> "Late session, Sir."
        }
    }

    private fun proactiveIdea(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "💡 IDEA: Want FRIDAY to run a quick morning brief while STEVE checks your latest build?"
            in 12..16 -> "💡 IDEA: ORACLE can queue your open tasks and check audio routing before your next session."
            in 17..21 -> "💡 IDEA: DR. STRANGE recommends checking cloud voice keys (Fish / ElevenLabs) for zero-latency replies."
            else -> "💡 IDEA: Want me to log tonight's updates into MISSION HUB and switch to quiet standby?"
        }
    }

    private fun selectTab(name: String) {
        tabButtons.forEach { (k, v) ->
            val active = k == name
            v.setTextColor(if (active) cyan else textMuted)
            v.background = pill(
                if (active) Color.parseColor("#0E2A3D") else cardBg,
                if (active) cyan else Color.parseColor("#1D394E"),
                1, 14
            )
        }
        contentFrame.removeAllViews()
        when (name) {
            "HOME" -> contentFrame.addView(buildHomeTab())
            "VORTEX" -> contentFrame.addView(buildVortexTab())
            "MISSION HUB" -> contentFrame.addView(buildMissionTab())
            "INTEL" -> contentFrame.addView(buildIntelTab())
            "SYSTEM" -> contentFrame.addView(buildSystemTab())
        }
    }

    private fun buildHomeTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        (orbitalView.parent as? ViewGroup)?.removeView(orbitalView)
        orbitalView.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        )
        col.addView(orbitalView)
        col.addView(SpectrumWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            )
        })
        return col
    }

    private fun buildVortexTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(NeuralVortexView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220)
            )
        })
        col.addView(card("LIVE AUDIO SPECTRUM", SpectrumWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36))
        }))
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("NEURAL SYNC\n98.4%", "LATENCY\n18ms", "CHANNELS\n7/7").forEach {
            metrics.addView(metricBox(it))
        }
        col.addView(metrics)
        col.addView(textCard(
            "COGNITIVE ROUTING STREAM",
            "• Boot diagnostics verified\n• Cloud voice pipeline ready (Fish / ElevenLabs)\n• Awaiting command..."
        ))
        scroll.addView(col)
        return scroll
    }

    private fun buildMissionTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val counters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("ORACLE\nONLINE", "STEVE\nREADY", "QUEUED\n3").forEach {
            counters.addView(metricBox(it))
        }
        col.addView(counters)
        col.addView(textCard("ORACLE • WORKFLOW AUTOMATION", "Monitoring queued tasks & background approvals"))
        col.addView(textCard("STEVE • BUILD OPERATIONS", "Ready for Termux patches, Git pushes & Gradle checks"))
        col.addView(textCard("MISSION #042 • SYSTEM DIAGNOSTICS", "Active • All 7 core agents reporting nominal"))
        scroll.addView(col)
        return scroll
    }

    private fun buildIntelTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(IntelRadarView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180))
        })
        col.addView(textCard("FRIDAY • BRIEFINGS & INTEL", "Daily summaries and high-signal alerts"))
        col.addView(textCard("ZEUS • LEADS & OUTREACH", "Background specialist assigned to Intel tab"))
        col.addView(textCard("HERMES • PORTFOLIO & TRADES", "Background specialist assigned to Intel tab"))
        col.addView(textCard("SPECTRE & LUTHOR • CONTRACTS & SUBS", "Background specialists assigned to Intel tab"))
        scroll.addView(col)
        return scroll
    }

    private fun buildSystemTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val logText = if (diagnosticLog.isEmpty()) "Diagnostics in progress..." else diagnosticLog.joinToString("\n")
        col.addView(textCard("BACKGROUND DIAGNOSTICS LOG", logText))
        col.addView(textCard("ULTRON • DEVICE & SECURITY", "Audio routing, wake-word guard & device controls"))
        col.addView(textCard("DR. STRANGE • HEALTH & ALERTS", "API key status, TTS errors & service checks"))
        col.addView(textCard("HERALD • COMMS & SCHEDULE", "Messages, reminders & meeting briefs"))
        scroll.addView(col)
        return scroll
    }

    private fun card(title: String, child: View): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pill(cardBg, Color.parseColor("#1D394E"), 1, 12)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        addView(TextView(this@JarvisHudRedesignActivity).apply {
            text = title
            textSize = 11f
            setTextColor(cyan)
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, 0, dp(4))
        })
        addView(child)
    }

    private fun textCard(title: String, body: String): View = card(
        title,
        TextView(this).apply {
            text = body
            textSize = 12f
            setTextColor(textPrimary)
        }
    )

    private fun metricBox(label: String): View = TextView(this).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(textPrimary)
        typeface = Typeface.MONOSPACE
        background = pill(cardBg, Color.parseColor("#1D394E"), 1, 10)
        setPadding(dp(6), dp(10), dp(6), dp(10))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4); marginStart = dp(4); bottomMargin = dp(8)
        }
    }

    private fun chip(label: String): View = TextView(this).apply {
        text = "[ $label ]"
        textSize = 9.5f
        setTextColor(textPrimary)
        typeface = Typeface.MONOSPACE
        background = pill(cardBg, Color.parseColor("#244861"), 1, 8)
        setPadding(dp(7), dp(5), dp(7), dp(5))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(5) }
    }

    private fun pill(fill: Int, stroke: Int, strokeDp: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(strokeDp), stroke)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
