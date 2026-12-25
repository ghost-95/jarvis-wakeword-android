package com.jarvis.wakeword

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class JarvisTab(val title: String, val subtitle: String, val accent: Int) {
    HOME("HOME", "AUTONOMOUS ORCHESTRATION SYSTEM", 0xFF38D6FF.toInt()),
    VORTEX("VORTEX", "AUTONOMOUS MULTI-AGENT ORCHESTRATION", 0xFF38D6FF.toInt()),
    MISSION_HUB("MISSION HUB", "AUTONOMOUS EXECUTION HUB", 0xFF22C55E.toInt()),
    FINANCIAL_INTEL("FINANCIAL INTEL", "SEC EDGAR & INSIDER NETWORK", 0xFFF5A623.toInt()),
    MEMORY("MEMORY", "PERSISTENT COGNITIVE MEMORY BANK", 0xFFA855F7.toInt()),
    KNOWLEDGE_GRAPH("KNOWLEDGE GRAPH", "ENTITY RELATIONSHIPS & DISCLOSURES", 0xFF38D6FF.toInt()),
    VOICE_MODE("VOICE MODE", "REAL-TIME SPEECH HUB", 0xFF22C55E.toInt()),
    CODE_LAB("CODE LAB", "AUTONOMOUS DEVELOPMENT LAB", 0xFFA855F7.toInt()),
    SECURITY_GATE("SECURITY GATE", "RISK CLASSIFICATION & AUDIT", 0xFFEF4444.toInt()),
    SETTINGS("SETTINGS", "SYSTEM SETTINGS & DIAGNOSTICS", 0xFF38D6FF.toInt())
}

class OrbitalHudCanvas @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var accentColor: Int = 0xFF38D6FF.toInt()
        set(value) {
            field = value
            glowShader = null
            invalidate()
        }

    var nodes: List<String> = listOf("CORE", "RESEARCH", "PLAN", "CODE", "FINANCE", "SEC")
        set(value) {
            field = value
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowShader: RadialGradient? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glowShader = null
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val t = SystemClock.uptimeMillis() / 1000f
        val orbitR = min(w, h) * 0.34f

        if (glowShader == null) {
            val edge = Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            val mid = Color.argb(72, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            glowShader = RadialGradient(cx, cy, min(w, h) * 0.48f, mid, edge, Shader.TileMode.CLAMP)
        }

        paint.style = Paint.Style.FILL
        paint.shader = glowShader
        canvas.drawCircle(cx, cy, min(w, h) * 0.48f, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        listOf(0.55f, 0.8f, 1.05f).forEachIndexed { idx, mult ->
            paint.strokeWidth = d * (if (idx == 1) 1.3f else 0.8f)
            paint.color = Color.argb(45 + idx * 18, 90, 195, 255)
            canvas.drawCircle(cx, cy, orbitR * mult, paint)
        }

        paint.textAlign = Paint.Align.CENTER
        paint.textSize = d * 9.5f
        paint.typeface = Typeface.MONOSPACE

        nodes.forEachIndexed { i, label ->
            val angle = (i * (2.0 * PI / nodes.size) - PI / 2.0 + t * 0.14).toFloat()
            val nx = cx + cos(angle) * orbitR
            val ny = cy + sin(angle) * orbitR

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d * 1.2f
            paint.color = Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            canvas.drawLine(cx, cy, nx, ny, paint)

            paint.style = Paint.Style.FILL
            paint.color = 0xCC091421.toInt()
            canvas.drawCircle(nx, ny, d * 18f, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d * 1.8f
            paint.color = accentColor
            canvas.drawCircle(nx, ny, d * 18f, paint)

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawText(label, nx, ny + d * 3f, paint)
        }

        val pulseR = d * (26f + 2.5f * sin(t * 2.8f))
        paint.style = Paint.Style.FILL
        paint.color = 0xFF0D1B2B.toInt()
        canvas.drawCircle(cx, cy, pulseR, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * 2.4f
        paint.color = accentColor
        canvas.drawCircle(cx, cy, pulseR, paint)

        paint.color = 0xFFE6F4FF.toInt()
        paint.textSize = d * 10.5f
        canvas.drawText("JARVIS", cx, cy + d * 3.5f, paint)

        postInvalidateDelayed(33)
    }
}

class JarvisHudLayout(
    context: Context,
    private val onSendPrompt: (String) -> Unit = {},
    private val onMicClick: () -> Unit = {}
) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private val subtitleView = TextView(context)
    private val orbCanvas = OrbitalHudCanvas(context)
    private val cardTitle = TextView(context)
    private val cardBody = TextView(context)
    private val tabButtons = mutableMapOf<JarvisTab, Button>()

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF040A12.toInt())

        addView(buildHeader(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(buildTabStrip(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            val pad = (12 * d).toInt()
            setPadding(pad, pad, pad, pad)
        }

        orbCanvas.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (270 * d).toInt())
        body.addView(orbCanvas)

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundColor(0xFF091421.toInt())
            val pad = (14 * d).toInt()
            setPadding(pad, pad, pad, pad)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * d).toInt()
            }
        }
        cardTitle.setTextColor(0xFFE6F4FF.toInt())
        cardTitle.textSize = 15f
        cardTitle.typeface = Typeface.DEFAULT_BOLD
        cardBody.setTextColor(0xFF8AA4B8.toInt())
        cardBody.textSize = 13f
        cardBody.setPadding(0, (6 * d).toInt(), 0, 0)
        card.addView(cardTitle)
        card.addView(cardBody)
        body.addView(card)

        scroll.addView(body)
        addView(scroll)
        addView(buildPromptDock(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        selectTab(JarvisTab.HOME)
    }

    private fun buildHeader(): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = (12 * d).toInt()
        setPadding(pad, pad, pad, (6 * d).toInt())

        val title = TextView(context).apply {
            text = "J.A.R.V.I.S."
            setTextColor(0xFFE6F4FF.toInt())
            textSize = 20f
            letterSpacing = 0.18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        subtitleView.setTextColor(0xFF8AA4B8.toInt())
        subtitleView.textSize = 10f
        subtitleView.gravity = Gravity.CENTER

        addView(title)
        addView(subtitleView)
    }

    private fun buildTabStrip(): HorizontalScrollView = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            val pad = (10 * d).toInt()
            setPadding(pad, (4 * d).toInt(), pad, (8 * d).toInt())
        }
        JarvisTab.entries.forEach { tab ->
            val btn = Button(context).apply {
                text = "[ ${tab.title} ]"
                textSize = 11f
                isAllCaps = false
                setOnClickListener { selectTab(tab) }
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = (8 * d).toInt()
                }
            }
            tabButtons[tab] = btn
            row.addView(btn)
        }
        addView(row)
    }

    private fun buildPromptDock(): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0xFF091421.toInt())
        val pad = (10 * d).toInt()
        setPadding(pad, pad, pad, pad)

        val input = EditText(context).apply {
            hint = "Ask J.A.R.V.I.S... (or say \"Hey JARVIS\")"
            setTextColor(0xFFE6F4FF.toInt())
            setHintTextColor(0xFF8AA4B8.toInt())
            textSize = 13f
            setBackgroundColor(0xFF040A12.toInt())
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val micBtn = Button(context).apply {
            text = "MIC"
            setOnClickListener { onMicClick() }
        }
        val sendBtn = Button(context).apply {
            text = "SEND"
            setOnClickListener { onSendPrompt(input.text.toString()) }
        }
        addView(input)
        addView(micBtn)
        addView(sendBtn)
    }

    fun selectTab(tab: JarvisTab) {
        subtitleView.text = tab.subtitle
        orbCanvas.accentColor = tab.accent
        tabButtons.forEach { (t, btn) ->
            val active = t == tab
            btn.setTextColor(if (active) 0xFF040A12.toInt() else 0xFFE6F4FF.toInt())
            btn.setBackgroundColor(if (active) tab.accent else 0xFF091421.toInt())
        }
        when (tab) {
            JarvisTab.HOME -> {
                orbCanvas.nodes = listOf("RESEARCH", "PLAN", "CODE", "FINANCE", "EXEC", "SEC")
                cardTitle.text = "Hello Sir, autonomous systems operational."
                cardBody.text = "02 Active Missions • 0 Reminders • ₹14,250 Index • 69% Battery"
            }
            JarvisTab.VORTEX -> {
                orbCanvas.nodes = listOf("CORE", "PLAN", "CODE", "FINANCE", "SEC", "SCOUT")
                cardTitle.text = "SYS_STATUS: ACTIVE · 24/7"
                cardBody.text = "Approval Queue: 1 Pending • Autonomous check passed"
            }
            JarvisTab.MISSION_HUB -> {
                orbCanvas.nodes = listOf("PLAN", "RESEARCH", "STRATEGY", "VALIDATE", "LAUNCH")
                cardTitle.text = "Mission #7108"
                cardBody.text = "Research Agent running • Coding Agent idling • Awaiting approval"
            }
            JarvisTab.FINANCIAL_INTEL -> {
                orbCanvas.nodes = listOf("10-Q", "BOARD", "SUBS", "FORM 4", "HOLDINGS")
                cardTitle.text = "NVDA | NVIDIA CORP"
                cardBody.text = "SEC EDGAR filing analyzer & insider transaction feed ready"
            }
            JarvisTab.MEMORY -> {
                orbCanvas.nodes = listOf("EPISODIC", "PREFS", "RULES", "GRAPH")
                cardTitle.text = "Persistent Cognitive Memory Bank"
                cardBody.text = "User preferences, learned autopilot rules & context cache"
            }
            JarvisTab.KNOWLEDGE_GRAPH -> {
                orbCanvas.nodes = listOf("FILINGS", "DIRECTORS", "SUPPLY", "INSIDERS", "PEERS")
                cardTitle.text = "Entity Relationships & Disclosures"
                cardBody.text = "Cross-entity executive overlap & SEC filing links"
            }
            JarvisTab.VOICE_MODE -> {
                orbCanvas.nodes = listOf("MIC", "LOCK", "DUCK", "TTS")
                cardTitle.text = "CORE · LISTENING"
                cardBody.text = "Background audio focus recovery & talk-over active"
            }
            JarvisTab.CODE_LAB -> {
                orbCanvas.nodes = listOf("BUILD", "TESTS", "LINT", "DIFF")
                cardTitle.text = "Autopilot.kt • Kotlin"
                cardBody.text = "Sandboxed verification & static analysis gate ready"
            }
            JarvisTab.SECURITY_GATE -> {
                orbCanvas.nodes = listOf("LOW", "MED", "HIGH", "AUDIT")
                cardTitle.text = "Risk Gateway: Operational"
                cardBody.text = "Low: auto • Medium: confirm • High: explicit approval"
            }
            JarvisTab.SETTINGS -> {
                orbCanvas.nodes = listOf("MODEL", "MIC", "FOCUS", "CACHE")
                cardTitle.text = "Model Routing & Diagnostics"
                cardBody.text = "Primary/fallback routing, wake-word & persistence controls"
            }
        }
    }
}
