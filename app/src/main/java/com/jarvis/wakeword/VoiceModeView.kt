package com.jarvis.wakeword

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class VoiceModeView(
    context: Context,
    private val onInterrupt: () -> Unit,
    private val onEnd: () -> Unit
) : FrameLayout(context) {

    private val cyan = Color.rgb(75, 211, 255)
    private val muted = Color.rgb(145, 169, 190)

    private val title = TextView(context)
    private val transcript = TextView(context)
    private val sphere = OrbView(context)
    private val status = TextView(context)
    private val transcriptScroll = ScrollView(context)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun panel(color: Int, radius: Int) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun actionButton(
        text: String,
        primary: Boolean,
        action: () -> Unit
    ) = TextView(context).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        minHeight = dp(54)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = panel(
            if (primary) Color.rgb(0, 112, 157)
            else Color.rgb(25, 39, 55),
            24
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    init {
        background = HudBackground(resources.displayMetrics.density)
        clipToPadding = false

        setPadding(dp(22), dp(12), dp(22), dp(12))

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            setOnApplyWindowInsetsListener { view, insets ->
                val top = insets.systemWindowInsetTop
                val bottom = insets.systemWindowInsetBottom
                view.setPadding(
                    dp(22),
                    top + dp(10),
                    dp(22),
                    bottom + dp(10)
                )
                insets
            }
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
        }

        title.apply {
            text = "J.A.R.V.I.S."
            textSize = 21f
            letterSpacing = 0.20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        content.addView(
            title,
            LinearLayout.LayoutParams(-1, dp(42))
        )

        status.apply {
            text = "READY"
            textSize = 12f
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
            setTextColor(cyan)
        }
        content.addView(
            status,
            LinearLayout.LayoutParams(-1, dp(32))
        )

        sphere.setOnClickListener { onInterrupt() }
        content.addView(
            sphere,
            LinearLayout.LayoutParams(-1, 0, 1.45f).apply {
                topMargin = dp(5)
                bottomMargin = dp(5)
            }
        )

        transcript.apply {
            text = "I'm here, Sir."
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 235, 248))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setLineSpacing(dp(3).toFloat(), 1f)
        }

        transcriptScroll.apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(
                transcript,
                android.widget.FrameLayout.LayoutParams(-1, -2)
            )
        }

        content.addView(
            transcriptScroll,
            LinearLayout.LayoutParams(-1, 0, 0.72f).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        )

        val hint = TextView(context).apply {
            text = "Tap the orb to interrupt me."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(muted)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        content.addView(
            hint,
            LinearLayout.LayoutParams(-1, dp(38))
        )

        val controls = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }

        controls.addView(
            actionButton("Interrupt", true, onInterrupt),
            LinearLayout.LayoutParams(0, dp(58), 1f).apply {
                marginEnd = dp(7)
            }
        )

        controls.addView(
            actionButton("End session", false, onEnd),
            LinearLayout.LayoutParams(0, dp(58), 1f).apply {
                marginStart = dp(7)
            }
        )

        content.addView(
            controls,
            LinearLayout.LayoutParams(-1, dp(66))
        )

        addView(
            content,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
        )
    }

    private var lastState = WakeWordService.STATE_STANDBY

    fun showAgent() {
        sphere.tint = Brain.agent.color
        update(lastState)
    }

    fun update(state: String, detail: String = "", level: Float = 0f) {
        lastState = state
        sphere.tint = Brain.agent.color
        sphere.setMode(state, level)

        status.text = when (state) {
            WakeWordService.STATE_LISTENING -> "LISTENING"
            WakeWordService.STATE_THINKING -> "${Brain.agent.name} · THINKING"
            WakeWordService.STATE_SPEAKING -> "${Brain.agent.name} · SPEAKING"
            WakeWordService.STATE_ERROR -> "ATTENTION REQUIRED"
            WakeWordService.STATE_STOPPED -> "SESSION ENDED"
            else -> "JARVIS READY"
        }

        status.setTextColor(
            if (state == WakeWordService.STATE_ERROR)
                Color.rgb(255, 130, 115)
            else cyan
        )

        if (detail.isNotBlank()) {
            transcript.text = detail
            transcriptScroll.post {
                transcriptScroll.fullScroll(View.FOCUS_DOWN)
            }
        }
    }
}
