package com.jarvis.wakeword

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class JarvisHudRedesignActivity : AppCompatActivity() {
    private val bgDark = Color.parseColor("#050D16")
    private val cardBg = Color.parseColor("#0B1A2B")
    private val cyan = Color.parseColor("#38E8FF")
    private val textPrimary = Color.parseColor("#E6F7FF")
    private val textMuted = Color.parseColor("#7CA2B8")

    private lateinit var contentFrame: FrameLayout
    private lateinit var subtitleText: TextView
    private val tabButtons = mutableMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(12), dp(14), dp(12), dp(10))
        }

        // Header
        val title = TextView(this).apply {
            text = "J.A.R.V.I.S."
            textSize = 24f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.2f
        }
        subtitleText = TextView(this).apply {
            text = "AVENGERS PROTOCOL • 7 CORE AGENTS • ONLINE"
            textSize = 11f
            setTextColor(textMuted)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(10))
        }
        root.addView(title)
        root.addView(subtitleText)

        // Top tab bar
        val tabs = listOf("HOME", "VORTEX", "MISSION HUB", "FINANCIAL INTEL")
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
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

        // Dynamic tab content area
        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(8) }
        }
        root.addView(contentFrame)

        // Bottom control chips
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        }
        listOf("INTERRUPT", "TALK", "TEXT CHAT", "END SESSION").forEach { label ->
            chips.addView(chip(label))
        }
        root.addView(chips)

        // Live input bar
        val inputBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pill(cardBg, cyan, 1, 24)
            setPadding(dp(14), dp(8), dp(8), dp(8))
        }
        val hint = TextView(this).apply {
            text = "Speak now... J.A.R.V.I.S. is listening"
            setTextColor(textMuted)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val mic = TextView(this).apply {
            text = "🎙"
            textSize = 16f
            gravity = Gravity.CENTER
            background = pill(Color.parseColor("#0F2D42"), cyan, 2, 20)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        inputBar.addView(hint)
        inputBar.addView(mic)
        root.addView(inputBar)

        setContentView(root)
        selectTab("HOME")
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
            "HOME" -> {
                subtitleText.text = "AVENGERS PROTOCOL • 7 CORE AGENTS • ONLINE"
                contentFrame.addView(buildHomeTab())
            }
            "VORTEX" -> {
                subtitleText.text = "NEURAL ROUTING & COGNITIVE STREAM"
                contentFrame.addView(buildVortexTab())
            }
            "MISSION HUB" -> {
                subtitleText.text = "AUTONOMOUS MISSIONS & PIPELINES"
                contentFrame.addView(buildMissionTab())
            }
            "FINANCIAL INTEL" -> {
                subtitleText.text = "MARKET INTEL & OPERATION ANALYTICS"
                contentFrame.addView(buildFinancialTab())
            }
        }
    }

    private fun buildHomeTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val orbital = OrbitalBrainView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            onAgentTap = { agent ->
                Toast.makeText(this@JarvisHudRedesignActivity, agent.label, Toast.LENGTH_SHORT).show()
            }
        }
        val wave = SpectrumWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
            )
        }
        col.addView(orbital)
        col.addView(wave)
        return col
    }

    private fun buildVortexTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val vortex = VortexView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)
            )
        }
        col.addView(vortex)
        col.addView(card("LIVE AUDIO SPECTRUM", SpectrumWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36))
        }))
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("NEURAL SYNC\n98.4%", "LATENCY\n18ms", "CHANNELS\n4/7").forEach {
            metrics.addView(metricBox(it))
        }
        col.addView(metrics)
        col.addView(textCard(
            "COGNITIVE ROUTING STREAM",
            "• Intent processed → routing to STEVE & FRIDAY\n• Cloud voice cache ready (Fish / ElevenLabs)\n• Context memory: 4 active threads"
        ))
        scroll.addView(col)
        return scroll
    }

    private fun buildMissionTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val counters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("14 / 37\nACTIVE", "21\nCOMPLETED", "2\nFAILED").forEach {
            counters.addView(metricBox(it))
        }
        col.addView(counters)
        val addBtn = TextView(this).apply {
            text = "+ CREATE NEW MISSION"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(cyan)
            typeface = Typeface.MONOSPACE
            background = pill(Color.parseColor("#0D2436"), cyan, 1, 10)
            setPadding(0, dp(10), 0, dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8); bottomMargin = dp(10) }
        }
        col.addView(addBtn)
        col.addView(textCard("MISSION #042 • SYSTEM DIAGNOSTICS", "82% • RESEARCH → PLANNING → CODING → QA"))
        col.addView(textCard("MISSION #041 • LEAD OUTREACH AUTOMATION", "COMPLETED • 3,280 leads synchronized"))
        col.addView(textCard("MISSION #059 • CODEBASE REFACTORING", "WAITING FOR APPROVAL • CODING / TESTING"))
        scroll.addView(col)
        return scroll
    }

    private fun buildFinancialTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(IntelRadarView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190))
        })
        col.addView(textCard("MARKET INTELLIGENCE", "⚠ LIVE -11% Nvidia alert • Monitoring trend"))
        col.addView(textCard("LEAD CONVERSIONS (ZEUS)", "3,280 leads • 95 joined in 24h • 9 emails sent"))
        col.addView(textCard("PORTFOLIO & TRADES (HERMES)", "\$13.81 net loss • 110 trades in 60 days"))
        col.addView(textCard("CONTRACTS & SUBS (SPECTRE & LUTHOR)", "24 contracts on file • 18 subscriptions tracked"))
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
