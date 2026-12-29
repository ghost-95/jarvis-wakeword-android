package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import org.json.JSONObject

class MissionsActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private lateinit var summary: android.widget.TextView
    private var shown = ""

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
        shown = ""
        render()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = HudDesign.color(HudDesign.BACKGROUND)
        window.navigationBarColor = HudDesign.color(HudDesign.BACKGROUND)

        val page = HudDesign.page(this)

        page.addView(HudDesign.heading(
            this,
            "MISSION CONTROL",
            "AUTONOMOUS WORKFLOW ORCHESTRATION"
        ))

        page.addView(HudDesign.row(
            this,
            HudDesign.status(this, "MISSION ENGINE"),
            HudDesign.status(this, "LIVE MONITOR", true, HudDesign.BLUE)
        ))

        summary = HudDesign.text(this, "Loading mission telemetry…", 12f, HudDesign.MUTED)
        summary.setPadding(0, dp(16), 0, dp(8))
        page.addView(summary)

        page.addView(HudDesign.section(this, "Create new mission"))

        val goal = EditText(this).apply {
            hint = "Describe the objective for JARVIS…"
            setTextColor(HudDesign.color(HudDesign.WHITE))
            setHintTextColor(HudDesign.color(HudDesign.MUTED))
            textSize = 14f
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = HudDesign.panel(
                this@MissionsActivity, "#0D1927", "#356080", 14
            )
        }

        page.addView(goal, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10)
        })

        page.addView(action("＋  START MISSION", HudDesign.CYAN) {
            val objective = goal.text.toString().trim()
            if (objective.isNotEmpty()) {
                Missions.create(this, objective)
                goal.setText("")
                render()
            }
        })

        page.addView(HudDesign.section(this, "Mission activity"))

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        page.addView(list)

        setContentView(HudDesign.scrollPage(this, page))
    }

    override fun onResume() {
        super.onResume()
        if (Missions.all(this).any {
            it.optString("status") in listOf("PENDING", "PLANNING", "RUNNING") &&
                !it.optBoolean("paused")
        }) {
            Missions.start(this)
        }
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun render() {
        val tasks = Missions.all(this)
        val now = tasks.joinToString { it.toString() }
        if (now == shown) return
        shown = now

        val running = tasks.count {
            it.optString("status") in listOf("PLANNING", "RUNNING")
        }
        val waiting = tasks.count {
            it.optString("status") in setOf(Missions.ASK, "WAITING_FOR_APPROVAL")
        }
        val completed = tasks.count {
            it.optString("status") == "COMPLETED"
        }
        val failed = tasks.count {
            it.optString("status") == "FAILED"
        }

        val allSteps = tasks.flatMap { task ->
            val steps = task.optJSONArray("steps") ?: return@flatMap emptyList()
            (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
        }
        val doneSteps = allSteps.count { it.optString("status") == "DONE" }
        val failedSteps = allSteps.count { it.optString("status") == "FAILED" }
        val testedSteps = doneSteps + failedSteps
        val successRate = if (testedSteps == 0) 0 else doneSteps * 100 / testedSteps
        val averageDuration = allSteps.mapNotNull {
            it.optLong("durationMs").takeIf { duration -> duration > 0 }
        }.let { durations ->
            if (durations.isEmpty()) 0L else durations.average().toLong()
        }

        summary.text =
            "MISSIONS   ${tasks.size}     ACTIVE   $running     APPROVALS   $waiting\n" +
            "COMPLETED   $completed     FAILED   $failed\n" +
            "STEP ANALYTICS   $doneSteps passed   /   $failedSteps failed\n" +
            "TEST SUCCESS   $successRate%     AVG STEP TIME   ${durationLabel(averageDuration)}"

        list.removeAllViews()

        if (tasks.isEmpty()) {
            val empty = HudDesign.text(
                this,
                "NO MISSIONS RECORDED\n\nCreate an objective above to initialize your first workflow.",
                13f,
                HudDesign.MUTED
            )
            empty.background = HudDesign.panel(this)
            empty.setPadding(dp(16), dp(20), dp(16), dp(20))
            list.addView(empty)
            return
        }

        tasks.reversed().forEach { task ->
            list.addView(
                missionCard(task),
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(12)
                }
            )
        }
    }

    private fun missionCard(task: JSONObject): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = HudDesign.panel(this@MissionsActivity)
            setPadding(dp(15), dp(14), dp(15), dp(14))
        }

        val id = task.optLong("id")
        val status = task.optString("status", "UNKNOWN")
        val paused = task.optBoolean("paused")
        val steps = task.optJSONArray("steps")
        val count = steps?.length() ?: 0

        val done = if (steps == null) 0 else
            (0 until count).count {
                steps.optJSONObject(it)?.optString("status") == "DONE"
            }

        val accent = when (status) {
            "COMPLETED" -> HudDesign.GREEN
            "FAILED", "CANCELLED" -> HudDesign.RED
            "WAITING_FOR_APPROVAL", Missions.ASK, "ACTION_UNCERTAIN" -> HudDesign.AMBER
            else -> HudDesign.CYAN
        }

        card.addView(HudDesign.text(this, "MISSION  /  #$id", 9f, HudDesign.MUTED, true))

        card.addView(HudDesign.text(
            this,
            task.optString("goal", "Untitled mission"),
            16f,
            HudDesign.WHITE,
            true
        ).apply {
            setPadding(0, dp(7), 0, dp(10))
        })

        val visibleStatus = if (paused && status == "PENDING") "PAUSED" else status

        card.addView(HudDesign.status(
            this, "$visibleStatus   •   $done / $count STEPS", true, accent
        ))

        val progress = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = maxOf(count, 1)
            this.progress = done
            progressTintList = android.content.res.ColorStateList.valueOf(
                HudDesign.color(accent)
            )
            progressBackgroundTintList =
                android.content.res.ColorStateList.valueOf(Color.rgb(35, 51, 68))
        }

        card.addView(progress, LinearLayout.LayoutParams(-1, dp(7)).apply {
            topMargin = dp(12)
            bottomMargin = dp(10)
        })

        if (steps != null) {
            for (i in 0 until count) {
                val step = steps.optJSONObject(i) ?: continue
                val stepStatus = step.optString("status")
                val mark = when (stepStatus) {
                    "DONE" -> "✓"
                    "RUNNING" -> "◉"
                    "FAILED" -> "✕"
                    "ACTION_UNCERTAIN" -> "?"
                    else -> "○"
                }
                val stepColor = when (stepStatus) {
                    "DONE" -> HudDesign.GREEN
                    "FAILED" -> HudDesign.RED
                    "ACTION_UNCERTAIN" -> HudDesign.AMBER
                    "RUNNING" -> HudDesign.CYAN
                    else -> HudDesign.MUTED
                }

                val specialist = step.optString("specialistId", step.optString("agent"))
                val elapsed = durationLabel(step.optLong("durationMs"))
                card.addView(HudDesign.text(
                    this,
                    "$mark  ${step.optString("agent")}  /  ${step.optString("task")}\n" +
                        "     $specialist  •  $stepStatus  •  $elapsed",
                    12f,
                    stepColor
                ).apply {
                    setPadding(0, dp(5), 0, dp(5))
                })
            }
        }

        if (task.has("error")) {
            card.addView(HudDesign.text(
                this, "ERROR  /  ${task.optString("error")}", 12f, HudDesign.RED
            ))
        }

        card.addView(HudDesign.section(this, "Mission controls"))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        if (status in listOf("PENDING", "PLANNING", "RUNNING")) {
            if (paused) {
                controls.addView(action("RESUME", HudDesign.GREEN) {
                    Missions.resume(this@MissionsActivity, id)
                }, weighted())
            } else {
                controls.addView(action("PAUSE", HudDesign.AMBER) {
                    Missions.pause(this@MissionsActivity, id)
                }, weighted())
            }

            controls.addView(action("CANCEL", HudDesign.RED) {
                Missions.cancel(this@MissionsActivity, id)
            }, weighted())
        }

        controls.addView(action("LOG", HudDesign.BLUE) {
            val log = task.optJSONArray("log")
            val body = if (log == null) "No log available." else
                (0 until log.length()).joinToString("\n") { log.optString(it) }
            show("Mission log", body)
        }, weighted())

        controls.addView(action("TIMELINE", HudDesign.BLUE) {
            val events = task.optJSONArray("events")
            val body = if (events == null || events.length() == 0) {
                "No mission events recorded."
            } else {
                (0 until events.length()).mapNotNull { index ->
                    events.optJSONObject(index)
                }.sortedBy { it.optLong("timestamp") }.joinToString("\n\n") { event ->
                    val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                        .format(java.util.Date(event.optLong("timestamp")))
                    val step = event.optInt("step", 0).let {
                        if (it > 0) "  •  STEP $it" else ""
                    }
                    "$time  •  ${event.optString("type")}$step\n${event.optString("message")}"
                }
            }
            show("Mission event timeline", body)
        }, weighted())

        if (task.has("executionReport")) {
            controls.addView(action("REPORT", HudDesign.CYAN) {
                val report = task.optJSONObject("executionReport")
                val steps = task.optJSONArray("steps")
                val details = if (steps == null) "No step details." else
                    (0 until steps.length()).joinToString("\n\n") { index ->
                        val step = steps.optJSONObject(index) ?: JSONObject()
                        val output = if (step.has("error")) {
                            "Error: ${step.optString("error")}"
                        } else {
                            "Output: ${step.optString("output").take(700)}"
                        }
                        "STEP ${index + 1}  •  ${step.optString("status")}\n" +
                            "Specialist: ${step.optString("specialistId")}\n" +
                            "Task: ${step.optString("task")}\n" +
                            "Duration: ${durationLabel(step.optLong("durationMs"))}\n" +
                            "Test: ${step.optString("test")}\n$output"
                    }
                val reportText = if (report == null) "Execution report unavailable." else
                    "MISSION EXECUTION REPORT\n" +
                    "Total steps: ${report.optInt("totalSteps")}\n" +
                    "Completed: ${report.optInt("completedSteps")}\n" +
                    "Failed: ${report.optInt("failedSteps")}\n" +
                    "Skipped: ${report.optInt("skippedSteps")}\n" +
                    "Final review: ${if (report.optBoolean("reviewPassed")) "PASSED" else "NOT PASSED"}\n\n" +
                    details
                show("Detailed mission report", reportText)
            }, weighted())
        }

        if (task.has("result")) {
            controls.addView(action("RESULT", HudDesign.CYAN) {
                show(
                    "Mission result",
                    task.optString("result") + "\n\n— Review —\n" +
                        task.optString("verdict")
                )
            }, weighted())
        }

        card.addView(controls)

        if (status == Missions.ASK) {
            val ticket = Missions.ticket(task)
            card.addView(HudDesign.text(this, "ALLOW THIS PLAN?\n${Missions.plan(task)}", 12f, HudDesign.AMBER)
                .apply { setPadding(0, dp(12), 0, dp(8)) })
            card.addView(action("ALLOW AND RUN", HudDesign.GREEN) {
                Missions.allow(this@MissionsActivity, id, ticket)
            })
            card.addView(HudDesign.spacer(this, 7))
            card.addView(action("DENY", HudDesign.RED) { Missions.deny(this@MissionsActivity, id) })
        }

        if (status == "WAITING_FOR_APPROVAL") {
            card.addView(HudDesign.text(
                this, "HUMAN APPROVAL REQUIRED", 10f, HudDesign.AMBER, true
            ).apply {
                setPadding(0, dp(14), 0, dp(8))
            })

            card.addView(action("APPROVE AND SHARE", HudDesign.GREEN) {
                val result = task.optString("result")
                AlertDialog.Builder(this@MissionsActivity)
                    .setTitle("Confirm sharing")
                    .setMessage(result)
                    .setPositiveButton("Share") { _, _ ->
                        Missions.approve(this@MissionsActivity, id, result)?.let {
                            startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, it),
                                "Share"
                            ))
                        }
                    }
                    .setNegativeButton("Back", null)
                    .show()
            })

            card.addView(HudDesign.spacer(this, 7))

            card.addView(action("REJECT", HudDesign.RED) {
                AlertDialog.Builder(this@MissionsActivity)
                    .setTitle("Reject mission result?")
                    .setMessage("This will reject the pending result.")
                    .setNegativeButton("Back", null)
                    .setPositiveButton("Reject") { _, _ ->
                        Missions.reject(this@MissionsActivity, id)
                        shown = ""
                        render()
                    }
                    .show()
            })
        }

        return card
    }

    private fun durationLabel(milliseconds: Long): String {
        if (milliseconds <= 0L) return "—"
        val seconds = milliseconds / 1000L
        return if (seconds < 60L) "${seconds}s"
        else "${seconds / 60L}m ${seconds % 60L}s"
    }

    private fun weighted() = LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginEnd = dp(5)
    }

    private fun show(title: String, body: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(title, body))
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
