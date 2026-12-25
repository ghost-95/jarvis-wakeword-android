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

/** Central JARVIS brain core with orbital tracks, live data arcs, and orbiting agents. */
class VortexView(context: Context) : View(context) {

    var active = ""
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val seeds = FloatArray(110) { Random.nextFloat() }
    private val d = resources.displayMetrics.density
    private var glow: RadialGradient? = null
    private var coreGlow: RadialGradient? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val cx = w / 2f
        val cy = h / 2f
        glow = RadialGradient(
            cx, cy, maxOf(w * 0.44f, 1f),
            0x661658B8.toInt(), 0x00000000, Shader.TileMode.CLAMP
        )
        coreGlow = RadialGradient(
            cx, cy, maxOf(minOf(w, h) * 0.22f, 1f),
            0xCC64C8FF.toInt(), 0x00000000, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val busy = active.isNotEmpty()
        val speed = if (busy) 1.9f else 0.7f
        val baseR = minOf(width, height) * 0.11f
        val pulse = 1f + (if (busy) 0.14f else 0.06f) * sin(time * (if (busy) 5.5f else 2.6f))

        paint.shader = glow
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, width * 0.44f, paint)
        paint.shader = null

        val rx = width * 0.39f
        val ry = height * 0.36f
        paint.style = Paint.Style.STROKE
        for (ring in 1..3) {
            val scale = 0.52f + ring * 0.16f
            paint.strokeWidth = d * (if (ring == 2) 1.1f else 0.7f)
            paint.color = Color.argb(if (busy) 58 else 32, 95, 185, 255)
            canvas.drawOval(
                cx - rx * scale, cy - ry * scale,
                cx + rx * scale, cy + ry * scale,
                paint
            )
        }

        paint.strokeWidth = d * 0.75f
        for (i in 0 until 28) {
            val phase = i * 0.45f + time * speed
            path.reset()
            for (step in 0..24) {
                val t = step / 24f
                val wide = width * (0.03f + 0.14f * kotlin.math.abs(t - 0.5f)) * (0.55f + seeds[i])
                val x = cx + sin(phase + t * 7f) * wide
                val y = height * 0.05f + t * height * 0.90f
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            paint.color = Color.argb(if (busy) 92 else 58, 125, 205, 255)
            canvas.drawPath(path, paint)
        }

        paint.style = Paint.Style.FILL
        for (i in seeds.indices) {
            val t = (seeds[i] * 7f + time * speed * 0.09f) % 1f
            val x = cx + sin(i + time * speed + t * 6f) * width * 0.16f * seeds[(i + 31) % seeds.size]
            val alpha = (sin(t * PI).toFloat() * (if (busy) 245 else 185)).toInt().coerceIn(0, 255)
            paint.color = Color.argb(alpha, 210, 240, 255)
            canvas.drawCircle(x, height * (1f - t), d * (0.9f + seeds[(i + 7) % seeds.size] * 1.9f), paint)
        }

        paint.shader = coreGlow
        canvas.drawCircle(cx, cy, baseR * 2.2f * pulse, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * 2f
        paint.color = Color.argb(210, 120, 215, 255)
        canvas.drawCircle(cx, cy, baseR * pulse, paint)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(220, 16, 48, 86)
        canvas.drawCircle(cx, cy, baseR * 0.78f * pulse, paint)

        paint.textSize = d * 10.5f
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(225, 245, 255)
        canvas.drawText("JARVIS", cx, cy + d * 3.5f, paint)

        paint.textSize = d * 9f
        AGENTS.forEachIndexed { i, name ->
            val angle = i * (2 * PI / AGENTS.size).toFloat() + time * (if (busy) 0.18f else 0.09f)
            val x = cx + cos(angle) * rx
            val y = cy + sin(angle) * ry
            val on = name.equals(active, ignoreCase = true)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d * (if (on) 2.2f else 0.9f)
            paint.color = Color.argb(if (on) 235 else 55, 115, 195, 255)
            canvas.drawLine(x, y, cx, cy, paint)

            if (on) {
                val p = (time * 1.6f) % 1f
                val px = x + (cx - x) * p
                val py = y + (cy - y) * p
                paint.style = Paint.Style.FILL
                paint.color = COLORS[i]
                canvas.drawCircle(px, py, d * 4f, paint)
            }

            val radius = d * if (on) 18f + sin(time * 6.5f) * 2.5f else 13f
            paint.style = Paint.Style.FILL
            paint.color = (COLORS[i] and 0x00FFFFFF) or (if (on) 0xDD000000.toInt() else 0x55000000)
            canvas.drawCircle(x, y, radius, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d * (if (on) 2.6f else 1.5f)
            paint.color = COLORS[i]
            canvas.drawCircle(x, y, radius, paint)

            paint.style = Paint.Style.FILL
            paint.color = if (on) Color.rgb(255, 245, 190) else Color.WHITE
            canvas.drawText(name, x, y + radius + d * 11, paint)
        }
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
