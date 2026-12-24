package com.jarvis.wakeword

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.animation.ValueAnimator
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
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
    private var currentState = WakeWordService.STATE_STANDBY

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun panel(color: Int, radius: Float) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius.toInt()).toFloat()
        }

    private fun actionButton(text: String, primary: Boolean, action: () -> Unit) =
        TextView(context).apply {
            this.text = text
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = panel(
                if (primary) Color.rgb(0, 112, 157) else Color.rgb(25, 39, 55),
                24f
            )
            setOnClickListener { action() }
        }

    init {
        setBackgroundColor(Color.rgb(5, 11, 20))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(25), dp(28), dp(25), dp(24))
        }

        title.apply {
            text = "J.A.R.V.I.S."
            textSize = 19f
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        content.addView(title, LinearLayout.LayoutParams(-1, dp(42)))

        status.apply {
            text = "READY"
            textSize = 12f
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
            setTextColor(cyan)
        }
        content.addView(status, LinearLayout.LayoutParams(-1, dp(34)))

        content.addView(
            sphere,
            LinearLayout.LayoutParams(-1, 0, 1f).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        transcript.apply {
            text = "I'm here, Sir."
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 235, 248))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            minHeight = dp(76)
        }
        content.addView(transcript, LinearLayout.LayoutParams(-1, dp(100)))

        val hint = TextView(context).apply {
            text = "Speak naturally. You can interrupt me at any time."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(muted)
        }
        content.addView(hint, LinearLayout.LayoutParams(-1, dp(38)))

        val controls = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }
        controls.addView(
            actionButton("Interrupt", true, onInterrupt),
            LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                marginEnd = dp(8)
            }
        )
        controls.addView(
            actionButton("End session", false, onEnd),
            LinearLayout.LayoutParams(0, dp(54), 1f).apply {
                marginStart = dp(8)
            }
        )
        content.addView(controls, LinearLayout.LayoutParams(-1, dp(64)))

        addView(
            content,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
    }

    fun update(state: String, detail: String = "", level: Float = 0f) {
        currentState = state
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
            if (state == WakeWordService.STATE_ERROR) Color.rgb(255, 130, 115)
            else cyan
        )

        if (detail.isNotBlank()) transcript.text = detail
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

            val moving = state == WakeWordService.STATE_LISTENING ||
                state == WakeWordService.STATE_THINKING ||
                state == WakeWordService.STATE_SPEAKING

            if (moving && animator == null) {
                animator = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration = if (state == WakeWordService.STATE_THINKING) 2600L else 7000L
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
            canvas.drawCircle(cx - radius * 0.2f, cy - radius * 0.24f, radius * 0.12f, paint)
        }
    }
}
