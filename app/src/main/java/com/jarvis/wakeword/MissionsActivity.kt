package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Live view of the autonomous tasks: agents, progress, approvals and history. */
class MissionsActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var list: LinearLayout
    private var shown = ""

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
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        textSize = 12f
        setOnClickListener { click(); shown = ""; render() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(40))
        }
        page.addView(text("AUTONOMOUS TASKS", 20f, Color.rgb(150, 215, 245)))
        val goal = EditText(this).apply {
            hint = "Give me an objective…"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        page.addView(goal)
        page.addView(button("START MISSION") {
            val objective = goal.text.toString().trim()
            if (objective.isNotEmpty()) {
                Missions.create(this, objective)
                goal.setText("")
            }
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(list)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(6, 12, 20))
            addView(page)
        })
    }

    override fun onResume() {
        super.onResume()
        // Pick up work that was interrupted by a restart
        if (Missions.all(this).any { it.optString("status") in listOf("PENDING", "PLANNING", "RUNNING") && !it.optBoolean("paused") }) {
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
        list.removeAllViews()
        tasks.reversed().forEach { list.addView(card(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }) }
    }

    private fun card(task: JSONObject) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            setColor(Color.rgb(13, 27, 41))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.rgb(45, 90, 120))
        }
        val id = task.getLong("id")
        val status = task.getString("status")
        val paused = task.optBoolean("paused")
        val steps = task.getJSONArray("steps")
        val done = (0 until steps.length()).count { steps.getJSONObject(it).optString("status") == "DONE" }
        addView(text(task.getString("goal"), 16f))
        val color = when (status) {
            "COMPLETED" -> Color.rgb(90, 230, 140)
            "FAILED", "CANCELLED" -> Color.rgb(255, 110, 110)
            "WAITING_FOR_APPROVAL" -> Color.rgb(255, 190, 70)
            else -> Color.rgb(60, 220, 230)
        }
        addView(text((if (paused && status == "PENDING") "PAUSED" else status) + "  $done/${steps.length()}", 13f, color))
        addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = maxOf(steps.length(), 1)
            progress = done
        })
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val mark = when (step.optString("status")) { "DONE" -> "●"; "RUNNING" -> "◉"; "FAILED" -> "✕"; else -> "○" }
            addView(text("$mark ${step.getString("agent")} · ${step.getString("task")}", 13f, Color.rgb(160, 190, 210)))
        }
        if (task.has("error")) addView(text(task.getString("error"), 13f, Color.rgb(255, 140, 140)))

        val row = LinearLayout(context)
        if (status in listOf("PENDING", "PLANNING", "RUNNING")) {
            if (paused) row.addView(button("RESUME") { Missions.resume(context, id) })
            else row.addView(button("PAUSE") { Missions.pause(context, id) })
            row.addView(button("CANCEL") { Missions.cancel(context, id) })
        }
        if (status == "FAILED" || status == "CANCELLED") row.addView(button("RETRY") { Missions.resume(context, id) })
        if (task.has("result")) row.addView(button("RESULT") {
            show("Result", task.getString("result") + "\n\n— Review —\n" + task.optString("verdict"))
        })
        row.addView(button("LOG") {
            val log = task.getJSONArray("log")
            show("Log", (0 until log.length()).joinToString("\n") { log.getString(it) })
        })
        addView(row)
        if (status == "WAITING_FOR_APPROVAL") {
            addView(button("APPROVE AND SHARE") {
                val result = task.getString("result")
                AlertDialog.Builder(context).setTitle("Share exactly this?").setMessage(result)
                    .setPositiveButton("Share") { _, _ ->
                        Missions.approve(context, id, result)?.let {
                            startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), "Share"
                            ))
                        }
                    }
                    .setNegativeButton("Back", null).show()
            })
            addView(button("REJECT") { Missions.reject(context, id) })
        }
    }

    private fun show(title: String, body: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(body)
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, body))
            }
            .setNegativeButton("Close", null).show()
    }
}
