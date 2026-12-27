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
import android.widget.ProgressBar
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
class LegacyVortexView(context: Context) : View(context) {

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

/** JARVIS central command dashboard with live agent orchestration. */
class VortexActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var core: LegacyVortexView
    private lateinit var stats: TextView
    private lateinit var queue: LinearLayout
    private lateinit var timeline: TextView
    private lateinit var power: TextView
    private lateinit var missionFocus: TextView
    private lateinit var missionProgress: ProgressBar
    private lateinit var agentTelemetry: TextView

    private val refresh = object : Runnable {
        override fun run() {
            render()
            main.postDelayed(this, 1500)
        }
    }

    private fun dp(value: Int) = HudDesign.dp(this, value)

    private fun action(
        label: String,
        accent: String = HudDesign.CYAN,
        click: () -> Unit
    ): View = HudDesign.action(this, label, accent) {
        click()
        render()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)

        window.statusBarColor = HudDesign.color(HudDesign.BACKGROUND)
        window.navigationBarColor = HudDesign.color(HudDesign.BACKGROUND)

        val page = HudDesign.page(this)

        page.addView(HudDesign.heading(
            this,
            "THE VORTEX",
            "CENTRAL INTELLIGENCE & AGENT COMMAND"
        ))

        page.addView(HudDesign.row(
            this,
            HudDesign.status(this, "CORE ONLINE", true, HudDesign.GREEN),
            HudDesign.status(this, "AGENT NETWORK", true, HudDesign.CYAN)
        ))

        page.addView(HudDesign.section(this, "Live system telemetry"))

        stats = HudDesign.text(
            this, "Synchronizing system telemetry…", 12f, HudDesign.MUTED
        )
        stats.background = HudDesign.panel(this, "#0D1927", "#28516E", 14)
        stats.setPadding(dp(14), dp(13), dp(14), dp(13))
        page.addView(stats)

        page.addView(HudDesign.section(this, "Neural agent network"))

        core = LegacyVortexView(this)
        page.addView(core, LinearLayout.LayoutParams(-1, dp(340)))

        page.addView(HudDesign.section(this, "Active intelligence"))

        missionFocus = HudDesign.text(
            this,
            "CORE STANDBY\nAwaiting mission assignment.",
            12f,
            HudDesign.WHITE,
            true
        )
        missionFocus.background = HudDesign.panel(
            this, "#0D1927", "#28516E", 14
        )
        missionFocus.setPadding(dp(15), dp(14), dp(15), dp(14))
        page.addView(missionFocus)

        missionProgress = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 1
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(
                HudDesign.color(HudDesign.CYAN)
            )
            progressBackgroundTintList =
                android.content.res.ColorStateList.valueOf(Color.rgb(35, 51, 68))
        }
        page.addView(missionProgress, LinearLayout.LayoutParams(-1, dp(7)).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })

        agentTelemetry = HudDesign.text(
            this,
            "AGENT NETWORK  /  ALL NODES STANDBY",
            10f,
            HudDesign.MUTED,
            true
        )
        agentTelemetry.background = HudDesign.panel(
            this, "#0A1522", "#263E55", 12
        )
        agentTelemetry.setPadding(dp(13), dp(12), dp(13), dp(12))
        page.addView(agentTelemetry)

        page.addView(HudDesign.text(
            this,
            "RESEARCH  •  PLANNING  •  CODING\nFINANCE  •  WRITER  •  REVIEW",
            9f,
            HudDesign.MUTED,
            true
        ).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(5), 0, dp(12))
        })

        page.addView(HudDesign.section(this, "Autopilot control"))

        power = HudDesign.action(
            this, "SYNCHRONIZING AUTOPILOT…", HudDesign.GREEN
        ) {
            Autopilot.set(this, !Autopilot.on(this))
            render()
        }
        page.addView(power)

        page.addView(HudDesign.row(
            this,
            action("RUN NOW", HudDesign.CYAN) {
                startForegroundService(
                    Intent(this, MissionService::class.java).setAction("cycle")
                )
            },
            action("SET GOAL", HudDesign.BLUE) { askGoal() }
        ))

        page.addView(HudDesign.section(this, "Command shortcuts"))

        page.addView(HudDesign.row(
            this,
            action("MISSIONS", HudDesign.CYAN) {
                startActivity(Intent(this, MissionsActivity::class.java))
            },
            action("FINANCE", HudDesign.GREEN) {
                startActivity(Intent(this, FinanceActivity::class.java))
            }
        ))

        page.addView(HudDesign.row(
            this,
            action("APPROVED RULES", HudDesign.PURPLE) { showRules() },
            action("MISSION HISTORY", HudDesign.BLUE) {
                startActivity(Intent(this, MissionsActivity::class.java))
            }
        ))

        page.addView(HudDesign.section(this, "Human approval queue"))

        queue = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        page.addView(queue)

        page.addView(HudDesign.section(this, "System event timeline"))

        timeline = HudDesign.text(
            this, "Waiting for system events…", 11f, HudDesign.MUTED
        )
        timeline.background = HudDesign.panel(this, "#0D1927", "#263E55", 14)
        timeline.setPadding(dp(14), dp(13), dp(14), dp(13))
        page.addView(timeline)

        setContentView(HudDesign.scrollPage(this, page))

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9
            )
        }
    }

    override fun onResume() {
        super.onResume()
        main.removeCallbacks(refresh)
        render()
        main.postDelayed(refresh, 1500)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun askGoal() {
        val input = EditText(this).apply {
            setText(Autopilot.goal(this@VortexActivity))
            setTextColor(HudDesign.color(HudDesign.WHITE))
            setHintTextColor(HudDesign.color(HudDesign.MUTED))
            hint = "Enter JARVIS's long-term objective"
        }

        AlertDialog.Builder(this)
            .setTitle("Set Autopilot Goal")
            .setMessage("What should JARVIS work towards?")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                val goal = input.text.toString().trim()
                if (goal.isNotEmpty()) {
                    Autopilot.setGoal(this, goal)
                    render()
                }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun showRules() {
        val rules = Autopilot.lessons(this)
            .joinToString("\n\n")
            .ifEmpty { "No approved rules yet." }

        AlertDialog.Builder(this)
            .setTitle("JARVIS — Approved Rules")
            .setMessage(rules)
            .setPositiveButton("CLOSE", null)
            .setNegativeButton("FORGET ALL") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Clear approved rules?")
                    .setMessage("This will remove all learned Autopilot rules.")
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("CONFIRM") { _, _ ->
                        Autopilot.forget(this)
                        render()
                    }
                    .show()
            }
            .show()
    }

    private fun render() {
        val missions = Missions.all(this)

        val running = missions.lastOrNull {
            it.optString("status") in listOf("PLANNING", "RUNNING")
        }

// TODO_FIX_VORTEX:         core.active = when {
            running == null -> ""
            running.optString("status") == "PLANNING" -> "PLANNING"
            else -> {
                val steps = running.optJSONArray("steps")
                if (steps == null) {
                    "REVIEW"
                } else {
                    (0 until steps.length())
                        .mapNotNull { steps.optJSONObject(it) }
                        .firstOrNull {
                            it.optString("status") == "RUNNING"
                        }
                        ?.optString("agent")
                        ?: "REVIEW"
                }
            }
        }
// TODO_FIX_VORTEX:         core.invalidate()

// TODO_FIX_VORTEX:         val activeSteps = running?.optJSONArray("steps")
// TODO_FIX_VORTEX:         val stepCount = activeSteps?.length() ?: 0
// TODO_FIX_VORTEX:         val completedSteps = if (activeSteps == null) 0 else
            (0 until stepCount).count {
// TODO_FIX_VORTEX:                 activeSteps.optJSONObject(it)?.optString("status") == "DONE"
            }

// TODO_FIX_VORTEX:         val currentStep = if (activeSteps == null) null else
            (0 until stepCount)
// TODO_FIX_VORTEX:                 .mapNotNull { activeSteps.optJSONObject(it) }
                .firstOrNull { it.optString("status") == "RUNNING" }

// TODO_FIX_VORTEX:         val activeAgent = currentStep?.optString("agent")
            ?.takeIf { !it.isNullOrBlank() }
// TODO_FIX_VORTEX:             ?: core.active.ifBlank { "CORE STANDBY" }

        missionFocus.text = if (running == null) {
            val approvals = missions.count {
                it.optString("status") == "WAITING_FOR_APPROVAL"
            }
            if (approvals > 0) {
                "MISSION CONTROL\n$approvals mission(s) awaiting your approval."
            } else {
// TODO_FIX_VORTEX:                 "CORE STANDBY\nNo active mission. Awaiting your instructions."
            }
        } else {
            "ACTIVE OBJECTIVE\n${running.optString("goal")}\n\n" +
// TODO_FIX_VORTEX:                 "ACTIVE AGENT  /  $activeAgent\n" +
                (currentStep?.optString("task") ?: "Preparing next operation…")
        }

        missionProgress.max = maxOf(stepCount, 1)
        missionProgress.progress = completedSteps

        agentTelemetry.text =
            "NEURAL NETWORK  /  ${if (running == null) "STANDBY" else "ACTIVE"}\n" +
// TODO_FIX_VORTEX:             "CURRENT NODE  /  $activeAgent\n" +
            "MISSION PROGRESS  /  $completedSteps OF $stepCount STEPS"

        val done = missions.count {
            it.optString("status") == "COMPLETED"
        }
        val failed = missions.count {
            it.optString("status") == "FAILED"
        }
// TODO_FIX_VORTEX:         val active = missions.count {
            it.optString("status") in listOf("PLANNING", "RUNNING")
        }
        val waiting = missions.count {
            it.optString("status") == "WAITING_FOR_APPROVAL"
        }

        stats.text =
            "CYCLES     ${Autopilot.cycles(this)}\n" +
// TODO_FIX_VORTEX:             "ACTIVE     $active       COMPLETED     $done\n" +
            "FAILED     $failed       APPROVALS     $waiting\n" +
            "BATTERY    ${Autopilot.battery(this)}%       " +
            "FREE SPACE    ${Autopilot.freeGb(this)} GB"

        power.text = if (Autopilot.on(this)) {
            "■  STOP AUTOPILOT"
        } else {
            "▶  START AUTOPILOT"
        }

        val waitingMissions = missions.filter {
            it.optString("status") == "WAITING_FOR_APPROVAL"
        }
        val ideas = Autopilot.proposals(this)
        val events = Autopilot.events(this)

        timeline.text = events.takeLast(15)
            .reversed()
            .joinToString("\n")
            .ifEmpty { "No system events recorded yet." }

        queue.removeAllViews()

        if (ideas.isEmpty() && waitingMissions.isEmpty()) {
            val empty = HudDesign.text(
                this,
                "●  ALL CLEAR\n\nNo pending approvals. JARVIS is waiting for its next instruction.",
                12f,
                HudDesign.MUTED
            )
            empty.background = HudDesign.panel(this)
            empty.setPadding(dp(14), dp(16), dp(14), dp(16))
            queue.addView(empty)
        }

        waitingMissions.forEach { mission ->
            val id = mission.optLong("id")
            val result = mission.optString("result", "Mission result unavailable.")

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = HudDesign.panel(
                    this@VortexActivity, "#171D25", HudDesign.AMBER, 14
                )
                setPadding(dp(13), dp(12), dp(13), dp(12))
            }

            card.addView(HudDesign.text(
                this, "MISSION #$id — APPROVAL REQUIRED",
                10f, HudDesign.AMBER, true
            ))
            card.addView(HudDesign.text(
                this, mission.optString("goal"), 13f, HudDesign.WHITE, true
            ))
            card.addView(HudDesign.text(
                this, result, 11f, HudDesign.MUTED
            ))

            card.addView(action("REVIEW MISSION", HudDesign.GREEN) {
                startActivity(Intent(this, MissionsActivity::class.java))
            })

            queue.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(9)
            })
        }

        ideas.forEach { idea ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = HudDesign.panel(
                    this@VortexActivity, "#101E2E", "#8A7046", 14
                )
                setPadding(dp(13), dp(12), dp(13), dp(12))
            }

            card.addView(HudDesign.text(
                this, "AUTOPILOT PROPOSAL", 10f, HudDesign.AMBER, true
            ))
            card.addView(HudDesign.text(
                this, idea, 13f, HudDesign.WHITE
            ))

            card.addView(HudDesign.row(
                this,
                action("APPROVE", HudDesign.GREEN) {
                    Autopilot.decide(this, idea, true)
                },
                action("REJECT", HudDesign.RED) {
                    Autopilot.decide(this, idea, false)
                }
            ))

            queue.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(9)
            })
        }
    }
}
