package com.jarvis.wakeword

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class FinanceActivity : Activity() {

    private lateinit var query: EditText
    private lateinit var output: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(v: String, size: Float, color: Int = Color.rgb(232, 243, 250)) = TextView(this).apply {
        text = v
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        setTextColor(Color.rgb(200, 232, 255))
        background = GradientDrawable().apply {
            setColor(Color.rgb(13, 27, 41))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.rgb(45, 110, 160))
        }
        setOnClickListener { click() }
    }

    private fun row(vararg views: android.view.View) = LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = Color.rgb(3, 7, 16)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(36), dp(14), dp(36))
        }

        page.addView(text("FINANCIAL INTELLIGENCE", 20f, Color.rgb(255, 190, 70)))
        page.addView(text("SEC EDGAR • Insider Activity • Knowledge Graph • NSE/BSE Ready", 11f, Color.rgb(150, 190, 215)))

        query = EditText(this).apply {
            hint = "Ticker or company (e.g. NVDA, AMD, AAPL, TCS.NS)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(10, 20, 32))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(45, 110, 160))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        page.addView(query, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(10), 0, dp(8)) })

        page.addView(row(
            button("SEC FILINGS") { runAction("filings") },
            button("INSIDERS") { runAction("insiders") },
            button("GRAPH") { showGraph() }
        ))
        page.addView(row(
            button("RESEARCH") { runAction("research") },
            button("CLEAR GRAPH") {
                FinanceIntel.clearGraph(this)
                output.text = "Knowledge graph cleared."
            }
        ))

        output = text("Enter a ticker or company above. All reported data is kept distinct from AI commentary.", 13f, Color.rgb(210, 230, 245))
        page.addView(output, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(12), 0, 0) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(3, 7, 16))
            addView(page)
        })
    }

    private fun runAction(mode: String) {
        val target = query.text.toString().trim().uppercase()
        if (target.isEmpty()) {
            output.text = "Enter a ticker or company name first."
            return
        }
        output.text = "Working on $target ($mode)..."
        Thread {
            val result = when (mode) {
                "filings" -> FinanceIntel.lookupFilings(this, target)
                "insiders" -> FinanceIntel.lookupInsiders(this, target)
                else -> FinanceIntel.researchCompany(this, target)
            }
            runOnUiThread { output.text = result }
        }.start()
    }

    private fun showGraph() {
        val nodes = FinanceIntel.graphSummary(this)
        output.text = nodes.ifEmpty { "Knowledge graph is empty. Run a lookup first to link companies, filings, and entities." }
    }
}
