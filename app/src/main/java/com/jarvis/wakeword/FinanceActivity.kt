package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class FinanceActivity : Activity() {

    private lateinit var query: EditText
    private lateinit var output: TextView
    private lateinit var status: TextView
    private lateinit var buttons: LinearLayout

    private fun dp(value: Int) = HudDesign.dp(this, value)

    private fun action(
        label: String,
        accent: String = HudDesign.CYAN,
        click: () -> Unit
    ): View = HudDesign.action(this, label, accent, click)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)

        window.statusBarColor = HudDesign.color(HudDesign.BACKGROUND)
        window.navigationBarColor = HudDesign.color(HudDesign.BACKGROUND)

        val page = HudDesign.page(this)

        page.addView(HudDesign.heading(
            this,
            "FINANCIAL INTELLIGENCE",
            "MARKET RESEARCH • FILINGS • KNOWLEDGE GRAPH"
        ))

        page.addView(HudDesign.row(
            this,
            HudDesign.status(this, "RESEARCH ENGINE", true, HudDesign.GREEN),
            HudDesign.status(this, "SEC EDGAR", true, HudDesign.CYAN)
        ))

        page.addView(HudDesign.section(this, "Company lookup"))

        query = EditText(this).apply {
            hint = "Ticker or company (NVDA, AAPL, TCS.NS)"
            setTextColor(HudDesign.color(HudDesign.WHITE))
            setHintTextColor(HudDesign.color(HudDesign.MUTED))
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = HudDesign.panel(
                this@FinanceActivity, "#0D1927", "#356080", 14
            )
        }

        page.addView(query, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        page.addView(HudDesign.section(this, "Research operations"))

        page.addView(HudDesign.row(
            this,
            action("SEC FILINGS", HudDesign.CYAN) {
                runAction("filings")
            },
            action("INSIDER ACTIVITY", HudDesign.AMBER) {
                runAction("insiders")
            }
        ))

        page.addView(HudDesign.row(
            this,
            action("AI RESEARCH", HudDesign.GREEN) {
                runAction("research")
            },
            action("KNOWLEDGE GRAPH", HudDesign.PURPLE) {
                showGraph()
            }
        ))

        page.addView(action("CLEAR KNOWLEDGE GRAPH", HudDesign.RED) {
            confirmClear()
        })

        page.addView(HudDesign.section(this, "Analysis output"))

        status = HudDesign.text(
            this, "● SYSTEM READY", 10f, HudDesign.GREEN, true
        )
        status.setPadding(0, dp(5), 0, dp(8))
        page.addView(status)

        output = HudDesign.text(
            this,
            "Enter a company ticker or name to begin.\n\n" +
                "Reported information and AI-generated commentary are displayed separately.",
            13f,
            HudDesign.WHITE
        )

        output.background = HudDesign.panel(
            this, "#0D1927", "#28516E", 16
        )
        output.setPadding(dp(15), dp(15), dp(15), dp(15))
        page.addView(output)

        page.addView(HudDesign.section(this, "Data integrity"))

        page.addView(HudDesign.text(
            this,
            "JARVIS distinguishes reported disclosures from AI analysis. " +
                "Research output is not a verified investment signal.",
            11f,
            HudDesign.MUTED
        ))

        setContentView(HudDesign.scrollPage(this, page))
    }

    private fun runAction(mode: String) {
        val target = query.text.toString().trim().uppercase()

        if (target.isEmpty()) {
            status.text = "● INPUT REQUIRED"
            status.setTextColor(HudDesign.color(HudDesign.AMBER))
            output.text = "Enter a ticker or company name first."
            return
        }

        status.text = "● PROCESSING — $mode"
        status.setTextColor(HudDesign.color(HudDesign.CYAN))
        output.text = "JARVIS is processing $target…"

        Thread {
            val result = runCatching {
                when (mode) {
                    "filings" -> FinanceIntel.lookupFilings(this, target)
                    "insiders" -> FinanceIntel.lookupInsiders(this, target)
                    else -> FinanceIntel.researchCompany(this, target)
                }
            }.getOrElse {
                "Research failed: ${it.message ?: "Unknown error"}"
            }

            runOnUiThread {
                status.text = "● ANALYSIS COMPLETE"
                status.setTextColor(HudDesign.color(HudDesign.GREEN))
                output.text = result
            }
        }.start()
    }

    private fun showGraph() {
        status.text = "● KNOWLEDGE GRAPH"
        status.setTextColor(HudDesign.color(HudDesign.PURPLE))

        val nodes = FinanceIntel.graphSummary(this)

        output.text = nodes.ifEmpty {
            "KNOWLEDGE GRAPH EMPTY\n\n" +
                "Run a company lookup or research operation to begin creating relationships."
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Clear financial knowledge graph?")
            .setMessage(
                "This will remove saved financial entities and relationships. " +
                    "This action cannot be undone."
            )
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CLEAR") { _, _ ->
                FinanceIntel.clearGraph(this)
                status.text = "● GRAPH CLEARED"
                status.setTextColor(HudDesign.color(HudDesign.AMBER))
                output.text = "Financial knowledge graph cleared."
            }
            .show()
    }
}
