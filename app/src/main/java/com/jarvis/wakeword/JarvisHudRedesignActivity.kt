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
    private val bgDark = Color.parseColor("#040B14")
    private val cardBg = Color.parseColor("#0A1929")
    private val cyan = Color.parseColor("#38E8FF")
    private val emerald = Color.parseColor("#34D399")
    private val red = Color.parseColor("#EF4444")
    private val textPrimary = Color.parseColor("#E6F7FF")
    private val textMuted = Color.parseColor("#7CA2B8")

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var rootFrame: FrameLayout
    private lateinit var contentFrame: FrameLayout
    private lateinit var subtitleText: TextView
    private lateinit var briefingBanner: TextView
    private lateinit var orbitalView: OrbitalBrainView
    private val tabButtons = mutableMapOf<String, TextView>()
    private var lockOverlay: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        orbitalView = OrbitalBrainView(this).apply {
            spinSpeedMultiplier = 2.6f
            wakePhase = true
            onAgentTap = { agent ->
                when (agent.id) {
                    "friday" -> selectTab("REPORT")
                    "ultron" -> triggerUltronPowerDown()
                    else -> Toast.makeText(
                        this@JarvisHudRedesignActivity,
                        "${agent.name} • ${agent.role} [${agent.status}]",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }

        shell.addView(TextView(this).apply {
            text = "J.A.R.V.I.S. • COMMAND CENTRE"
            textSize = 20f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
        })

        subtitleText = TextView(this).apply {
            text = "WAKE RING • SCANNING 7 AGENTS..."
            textSize = 11f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(6))
        }
        shell.addView(subtitleText)

        val tabs = listOf("COMMAND", "3D", "VERTICALS", "REPORT", "PROJECTS")
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.forEach { name ->
            val btn = TextView(this).apply {
                text = name
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setPadding(dp(11), dp(6), dp(11), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener { selectTab(name) }
            }
            tabButtons[name] = btn
            tabRow.addView(btn)
        }
        tabScroll.addView(tabRow)
        shell.addView(tabScroll)

        briefingBanner = TextView(this).apply {
            text = "Wake up, Jarvis... running background diagnostics."
            textSize = 11.5f
            setTextColor(textPrimary)
            typeface = Typeface.MONOSPACE
            background = pill(cardBg, cyan, 1, 10)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        shell.addView(briefingBanner)

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(6) }
        }
        shell.addView(contentFrame)

        val dockScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(4), 0, dp(4))
        }
        val dockRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        orbitalView.agents.forEach { agent ->
            val badge = TextView(this).apply {
                text = "${agent.name}\n${agent.role}"
                textSize = 9.5f
                gravity = Gravity.CENTER
                setTextColor(textPrimary)
                typeface = Typeface.MONOSPACE
                background = pill(cardBg, agent.color, 1, 8)
                setPadding(dp(9), dp(6), dp(9), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (agent.id == "friday") selectTab("REPORT")
                    else if (agent.id == "ultron") triggerUltronPowerDown()
                    else Toast.makeText(this@JarvisHudRedesignActivity, "${agent.name} standing by", Toast.LENGTH_SHORT).show()
                }
            }
            dockRow.addView(badge)
        }
        dockScroll.addView(dockRow)
        shell.addView(dockScroll)

        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pill(cardBg, cyan, 1, 22)
            setPadding(dp(12), dp(6), dp(8), dp(6))
        }
        actionBar.addView(TextView(this).apply {
            text = "Awaiting command... (\"Load report\" / \"Power down\")"
            setTextColor(textMuted)
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        actionBar.addView(TextView(this).apply {
            text = "REPORT"
            textSize = 10f
            setTextColor(emerald)
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { selectTab("REPORT") }
        })
        actionBar.addView(TextView(this).apply {
            text = "LOCK"
            textSize = 10f
            setTextColor(red)
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { triggerUltronPowerDown() }
        })
        shell.addView(actionBar)

        rootFrame = FrameLayout(this)
        rootFrame.addView(shell)
        setContentView(rootFrame)

        selectTab("COMMAND")
        runBootSequence()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun runBootSequence() {
        lockOverlay?.let { rootFrame.removeView(it) }
        lockOverlay = null
        orbitalView.wakePhase = true
        orbitalView.spinSpeedMultiplier = 2.6f
        orbitalView.agents.forEach { it.status = "CHECKING..." }

        handler.postDelayed({
            orbitalView.wakePhase = false
            orbitalView.spinSpeedMultiplier = 1.6f
            orbitalView.invalidate()
        }, 1600L)

        orbitalView.agents.forEachIndexed { idx, agent ->
            handler.postDelayed({
                agent.status = "ONLINE"
                briefingBanner.text = "Diagnostics: ${agent.name} online (${idx + 1}/7)"
                orbitalView.invalidate()

                if (idx == orbitalView.agents.lastIndex) {
                    orbitalView.spinSpeedMultiplier = 1f
                    val session = sessionLabel()
                    subtitleText.text = "COMMAND CENTRE • 7/7 AGENTS ONLINE"
                    briefingBanner.text = "$session, sir. 39 items need you today: 12 decisions to approve and 27 tasks. FRIDAY has prepared the daily report. Would you like to see it?"
                    briefingBanner.background = pill(Color.parseColor("#0A222E"), emerald, 1, 10)
                }
            }, 1800L + (idx + 1) * 350L)
        }
    }

    private fun triggerUltronPowerDown() {
        val curtain = UltronLockCurtainView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { runBootSequence() }
        }
        lockOverlay = curtain
        rootFrame.addView(curtain)
        Toast.makeText(this, "ULTRON: Powering down & locking session (tap to wake)", Toast.LENGTH_SHORT).show()
    }

    private fun sessionLabel(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Late night session"
    }

    private fun selectTab(name: String) {
        tabButtons.forEach { (k, v) ->
            val active = k == name
            v.setTextColor(if (active) cyan else textMuted)
            v.background = pill(
                if (active) Color.parseColor("#0E2A3D") else cardBg,
                if (active) cyan else Color.parseColor("#1D394E"),
                1, 12
            )
        }
        contentFrame.removeAllViews()
        contentFrame.addView(
            when (name) {
                "REPORT" -> buildReportTab()
                "3D" -> buildOrbitalStage("3D CORE • ORBITAL TELEMETRY")
                "VERTICALS" -> buildKpiGrid("VERTICALS", listOf("150\nSIGNALS", "108\nACTIVE", "7\nAGENTS"))
                "PROJECTS" -> buildKpiGrid("PROJECTS", listOf("39\nITEMS", "12\nAPPROVALS", "27\nTASKS"))
                else -> buildCommandTab()
            }
        )
    }

    private fun buildCommandTab(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topRow.addView(metricBox("39\nNEEDS YOU"))
        topRow.addView(metricBox("12\nDECISIONS"))
        topRow.addView(metricBox("27\nTASKS"))
        col.addView(topRow)

        (orbitalView.parent as? ViewGroup)?.removeView(orbitalView)
        orbitalView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        col.addView(orbitalView)

        col.addView(SpectrumWaveView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
        })
        return col
    }

    private fun buildOrbitalStage(title: String): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = title
            textSize = 11f
            setTextColor(cyan)
            typeface = Typeface.MONOSPACE
        })
        (orbitalView.parent as? ViewGroup)?.removeView(orbitalView)
        orbitalView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        col.addView(orbitalView)
        return col
    }

    private fun buildKpiGrid(title: String, items: List<String>): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEach { row.addView(metricBox(it)) }
        col.addView(row)
        col.addView(panel(title, "Synced with Avengers 7-agent roster and waiting for command."))
        return col
    }

    private fun buildReportTab(): View {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(panel("DAILY REPORT • FRIDAY", "Today's report onscreen: 12 approval items queued, 27 tasks triaged, and zero critical blockers."))
        col.addView(panel("CHIP & SUPPLY BRIEF", "Executive summary card ready for voice readout or dismissal."))
        col.addView(panel("ACTION QUEUE", "• Approve 12 pending items\n• Review 27 active tasks\n• Say \"Ultron, power down\" to lock"))
        scroll.addView(col)
        return scroll
    }

    private fun panel(title: String, body: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pill(cardBg, Color.parseColor("#1D394E"), 1, 10)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
        addView(TextView(this@JarvisHudRedesignActivity).apply {
            text = title; textSize = 11f; setTextColor(cyan); typeface = Typeface.MONOSPACE
        })
        addView(TextView(this@JarvisHudRedesignActivity).apply {
            text = body; textSize = 12f; setTextColor(textPrimary); setPadding(0, dp(4), 0, 0)
        })
    }

    private fun metricBox(label: String): View = TextView(this).apply {
        text = label
        textSize = 11.5f
        gravity = Gravity.CENTER
        setTextColor(textPrimary)
        typeface = Typeface.MONOSPACE
        background = pill(cardBg, Color.parseColor("#1D394E"), 1, 9)
        setPadding(dp(6), dp(8), dp(6), dp(8))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4); marginStart = dp(4)
        }
    }

    private fun pill(fill: Int, stroke: Int, strokeDp: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(strokeDp), stroke)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
