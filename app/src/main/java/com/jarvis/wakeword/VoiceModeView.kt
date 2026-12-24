package com.jarvis.wakeword

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.LinearInterpolator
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
    private val sphere = Sphere(context)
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
        setBackgroundColor(Color.rgb(5, 11, 20))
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
                ScrollView.LayoutParams(-1, -2)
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
            text = "Speak naturally. You can interrupt me at any time."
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

    fun update(state: String, detail: String = "", level: Float = 0f) {
        sphere.update(state, level)

        status.text = when (state) {
            WakeWordService.STATE_LISTENING -> "LISTENING"
            WakeWordService.STATE_THINKING -> "THINKING"
            WakeWordService.STATE_SPEAKING -> "SPEAKING"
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

    override fun onDetachedFromWindow() {
        sphere.stop()
        super.onDetachedFromWindow()
    }

    private inner class Sphere(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var angle = 0f
        private var level = 0f
        private var state = WakeWordService.STATE_STANDBY
        private var animator: ValueAnimator? = null

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }

        fun update(newState: String, newLevel: Float) {
            state = newState
            level = newLevel.coerceIn(0f, 1f)

            val moving =
                state == WakeWordService.STATE_LISTENING ||
                state == WakeWordService.STATE_THINKING ||
                state == WakeWordService.STATE_SPEAKING

            if (moving && animator == null) {
                animator = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration =
                        if (state == WakeWordService.STATE_THINKING)
                            2600L else 7000L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        angle = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            } else if (!moving) {
                stop()
            }

            invalidate()
        }

        fun stop() {
            animator?.cancel()
            animator = null
            angle = 0f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val base = minOf(width, height) * 0.25f

            val pulse = when (state) {
                WakeWordService.STATE_LISTENING -> level * 0.16f
                WakeWordService.STATE_SPEAKING -> 0.09f
                WakeWordService.STATE_THINKING -> 0.035f
                else -> 0f
            }

            val radius = base * (1f + pulse)

            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, radius * 1.65f,
                intArrayOf(
                    Color.argb(65, 20, 190, 255),
                    Color.argb(20, 10, 110, 180),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius * 1.65f, paint)
            paint.shader = null

            paint.color = Color.rgb(15, 45, 67)
            paint.setShadowLayer(dp(24).toFloat(), 0f, 0f, cyan)
            canvas.drawCircle(cx, cy, radius, paint)
            paint.clearShadowLayer()

            paint.shader = RadialGradient(
                cx - radius * 0.3f,
                cy - radius * 0.35f,
                radius * 1.3f,
                intArrayOf(
                    Color.rgb(115, 230, 255),
                    Color.rgb(15, 119, 170),
                    Color.rgb(4, 17, 34)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius * 0.88f, paint)
            paint.shader = null

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.color = Color.argb(150, 100, 225, 255)
            canvas.drawCircle(cx, cy, radius * 1.22f, paint)

            canvas.save()
            canvas.rotate(angle, cx, cy)

            paint.strokeWidth = dp(4).toFloat()
            paint.color = Color.WHITE

            val arc = RectF(
                cx - radius * 1.42f,
                cy - radius * 1.42f,
                cx + radius * 1.42f,
                cy + radius * 1.42f
            )

            canvas.drawArc(arc, 25f, 75f, false, paint)
            canvas.drawArc(arc, 205f, 55f, false, paint)
            canvas.restore()

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(
                cx - radius * 0.2f,
                cy - radius * 0.24f,
                radius * 0.12f,
                paint
            )
        }
    }
}
