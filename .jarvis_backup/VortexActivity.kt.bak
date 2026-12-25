package com.jarvis.wakeword

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val AGENTS = listOf("RESEARCH", "PLANNING", "CODING", "FINANCE", "WRITER", "REVIEW")
private val COLORS = intArrayOf(
    0xFF46C8FF.toInt(), 0xFF5AE6A0.toInt(), 0xFFB07CFF.toInt(),
    0xFFFFBE46.toInt(), 0xFFFF6496.toInt(), 0xFFFF8A50.toInt()
)

/** The glowing core with the agents circling it. The working agent lights up. */
class VortexView(context: Context) : View(context) {

    var active = ""
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val seeds = FloatArray(90) { Random.nextFloat() }
    private val d = resources.displayMetrics.density
    private var glow: RadialGradient? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glow = RadialGradient(w / 2f, h / 2f, maxOf(w * 0.3f, 1f),
            0x881E78FF.toInt(), 0x00000000, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val speed = if (active.isEmpty()) 0.6f else 1.8f

        paint.shader = glow
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, width * 0.3f, paint)
        paint.shader = null

        // Twisting strands
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * 0.7f
        for (i in 0 until 26) {
            val phase = i * 0.48f + time * speed
            path.reset()
            for (step in 0..24) {
                val t = step / 24f
                val wide = width * (0.04f + 0.13f * kotlin.math.abs(t - 0.5f)) * (0.6f + seeds[i])
                val x = cx + sin(phase + t * 7f) * wide
                val y = height * 0.04f + t * height * 0.92f
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            paint.color = Color.argb(60 + (i % 5) * 18, 130, 200, 255)
            canvas.drawPath(path, paint)
        }

        // Rising sparks
        paint.style = Paint.Style.FILL
        for (i in seeds.indices) {
            val t = (seeds[i] * 7f + time * speed * 0.08f) % 1f
            val x = cx + sin(i + time * speed + t * 6f) * width * 0.13f * seeds[(i + 31) % seeds.size]
            paint.color = Color.argb((sin(t * PI).toFloat() * 230).toInt(), 200, 235, 255)
            canvas.drawCircle(x, height * (1f - t), d * (0.8f + seeds[(i + 7) % seeds.size] * 1.8f), paint)
        }

        // Agents in orbit
        val rx = width * 0.39f
        val ry = height * 0.36f
        paint.textSize = d * 9
        paint.textAlign = Paint.Align.CENTER
        AGENTS.forEachIndexed { i, name ->
            val angle = i * (2 * PI / AGENTS.size).toFloat() + time * 0.08f
            val x = cx + cos(angle) * rx
            val y = cy + sin(angle) * ry
            val on = name == active
            val radius = d * if (on) 17f + sin(time * 6) * 2 else 13f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d
            paint.color = Color.argb(if (on) 220 else 60, 120, 190, 255)
            canvas.drawLine(x, y, cx, cy, paint)
            paint.style = Paint.Style.FILL
            paint.color = (COLORS[i] and 0x00FFFFFF) or (if (on) 0xCC000000.toInt() else 0x44000000)
            canvas.drawCircle(x, y, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d * 1.5f
            paint.color = COLORS[i]
            canvas.drawCircle(x, y, radius, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawText(name, x, y + radius + d * 11, paint)
        }
        // About 30 frames a second, to spare the battery
        postInvalidateDelayed(33)
    }
}

/** Command centre: the core, live figures, your approval queue and the event timeline. */
class VortexActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var core: VortexView
    private lateinit var stats: TextView
    private lateinit var queue: LinearLayout
    private lateinit var timeline: TextView
    private lateinit var power: Button
    private var shown: String? = null

    private val refresh = object : Runnable {
        override fun run() {
            render()
            main.postDelayed(this, 1500)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun text(value: String, size: Float, color: Int = Color.rgb(232, 243, 250)) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.rgb(200, 232, 255))
        background = GradientDrawable().apply {
            setColor(Color.rgb(13, 27, 41))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.rgb(45, 110, 160))
        }
        setOnClickListener { click(); shown = null; render() }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = Color.rgb(3, 7, 16)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(36), dp(14), dp(36))
        }
        page.addView(text("THE VORTEX", 22f, Color.rgb(90, 170, 255)))
        stats = text("", 12f, Color.rgb(160, 200, 225))
        page.addView(stats)
        core = VortexView(this)
        page.addView(core, LinearLayout.LayoutParams(-1, dp(360)))
        power = button("") { Autopilot.set(this, !Autopilot.on(this)) }
        page.addView(row(power, button("RUN NOW") {
            startForegroundService(Intent(this, MissionService::class.java).setAction("cycle"))
        }))
        page.addView(row(button("SET GOAL") { askGoal() }, button("MISSIONS") {
            startActivity(Intent(this, MissionsActivity::class.java))
        }, button("FINANCE") {
            startActivity(Intent(this, FinanceActivity::class.java))
        }, button("RULES") { showRules() }))
        page.addView(text("YOU APPROVE", 15f, Color.rgb(255, 200, 110)))
        queue = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(queue)
        page.addView(text("TIMELINE", 15f, Color.rgb(90, 170, 255)))
        timeline = text("", 12f, Color.rgb(140, 175, 200))
        page.addView(timeline)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(3, 7, 16))
            addView(page)
        })
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
    }

    override fun onResume() {
        super.onResume()
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun askGoal() {
        val input = EditText(this).apply { setText(Autopilot.goal(this@VortexActivity)) }
        AlertDialog.Builder(this).setTitle("What should JARVIS work towards?").setView(input)
            .setPositiveButton("Save") { _, _ -> Autopilot.setGoal(this, input.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showRules() {
        val rules = Autopilot.lessons(this).joinToString("\n\n").ifEmpty { "No approved rules yet." }
        AlertDialog.Builder(this).setTitle("Approved rules").setMessage(rules)
            .setPositiveButton("Close", null)
            .setNegativeButton("Forget all") { _, _ -> Autopilot.forget(this) }.show()
    }

    private fun render() {
        val missions = Missions.all(this)
        val running = missions.lastOrNull { it.optString("status") in listOf("PLANNING", "RUNNING") }
        core.active = when {
            running == null -> ""
            running.optString("status") == "PLANNING" -> "PLANNING"
            else -> {
                val steps = running.getJSONArray("steps")
                (0 until steps.length()).map { steps.getJSONObject(it) }
                    .firstOrNull { it.optString("status") == "RUNNING" }?.optString("agent") ?: "REVIEW"
            }
        }
        val done = missions.count { it.optString("status") == "COMPLETED" }
        val failed = missions.count { it.optString("status") == "FAILED" }
        stats.text = "CYCLES ${Autopilot.cycles(this)}   DONE $done   FAILED $failed   " +
            "BATTERY ${Autopilot.battery(this)}%   FREE ${Autopilot.freeGb(this)} GB"
        power.text = if (Autopilot.on(this)) "■ STOP AUTOPILOT" else "▶ START AUTOPILOT"

        val waiting = missions.filter { it.optString("status") == "WAITING_FOR_APPROVAL" }
        val ideas = Autopilot.proposals(this)
        val events = Autopilot.events(this)
        val now = "$ideas${waiting.size}"
        timeline.text = events.takeLast(15).reversed().joinToString("\n")
        if (now == shown) return
        shown = now
        queue.removeAllViews()
        if (ideas.isEmpty() && waiting.isEmpty()) queue.addView(text("Nothing waiting.", 13f, Color.GRAY))
        if (waiting.isNotEmpty()) queue.addView(button("${waiting.size} mission(s) to approve") {
            startActivity(Intent(this, MissionsActivity::class.java))
        })
        ideas.forEach { idea ->
            queue.addView(text(idea, 13f))
            queue.addView(row(
                button("APPROVE") { Autopilot.decide(this, idea, true) },
                button("REJECT") { Autopilot.decide(this, idea, false) }
            ))
        }
    }
}
