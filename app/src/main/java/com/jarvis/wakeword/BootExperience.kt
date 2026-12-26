package com.jarvis.wakeword

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

object BootExperience {
    private val cyan = Color.rgb(70, 220, 255)
    private val muted = Color.rgb(145, 175, 195)
    private val background = Color.rgb(5, 12, 22)

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun greeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Good morning, Sir."
            in 12..16 -> "Good afternoon, Sir."
            in 17..21 -> "Good evening, Sir."
            else -> "Working late, Sir?"
        }
    }

    fun show(context: Context, tts: TextToSpeech?) {
        val dialog = Dialog(context, android.R.style.Theme_Material_NoActionBar)
        dialog.setCancelable(false)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 22), dp(context, 18), dp(context, 22), dp(context, 18))
            setBackgroundColor(background)
        }

        val reactor = ReactorView(context)
        root.addView(reactor, LinearLayout.LayoutParams(
            dp(context, 210), dp(context, 210)
        ).apply { gravity = Gravity.CENTER })

        val hello = TextView(context).apply {
            text = greeting()
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(context, 8), 0, dp(context, 5))
        }
        root.addView(hello)

        val subtitle = TextView(context).apply {
            text = "J.A.R.V.I.S.  ·  SYSTEM INITIALIZATION"
            textSize = 11f
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
            setTextColor(cyan)
            setPadding(0, 0, 0, dp(context, 14))
        }
        root.addView(subtitle)

        val checksTitle = TextView(context).apply {
            text = "SYSTEM DIAGNOSTICS"
            textSize = 12f
            letterSpacing = 0.12f
            setTextColor(cyan)
            setPadding(0, dp(context, 8), 0, dp(context, 8))
        }
        root.addView(checksTitle)

        val checksBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
            setBackgroundColor(Color.rgb(10, 23, 36))
        }
        root.addView(checksBox, LinearLayout.LayoutParams(
            -1, 0, 1f
        ))

        val agents = TextView(context).apply {
            text = "REGISTERED AGENTS  ·  ${Agents.all.size}\n" +
                Agents.all.joinToString("   ·   ") { it.name }
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(muted)
            setPadding(0, dp(context, 12), 0, dp(context, 10))
        }
        root.addView(agents)

        val continueButton = Button(context).apply {
            text = "CONTINUE"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(12, 105, 140))
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(continueButton, LinearLayout.LayoutParams(
            -1, dp(context, 50)
        ))

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        dialog.show()
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )

        val tone = runCatching {
            ToneGenerator(AudioManager.STREAM_MUSIC, 55)
        }.getOrNull()
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 260)
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { tone?.release() }
        }, 400)

        val spoken = greeting()
        runCatching {
            tts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "jarvis_boot_greeting")
        }

        val results = runCatching { Agents.checks(context) }.getOrDefault(emptyList())
        if (results.isEmpty()) {
            checksBox.addView(TextView(context).apply {
                text = "Diagnostics unavailable."
                setTextColor(Color.YELLOW)
                textSize = 13f
            })
        } else {
            results.forEach { (name, passed) ->
                checksBox.addView(TextView(context).apply {
                    text = "${if (passed) "✓" else "!"}   $name  —  ${if (passed) "READY" else "NEEDS ATTENTION"}"
                    textSize = 12f
                    setTextColor(if (passed) Color.rgb(95, 230, 170) else Color.rgb(255, 190, 90))
                    setPadding(0, dp(context, 5), 0, dp(context, 5))
                })
            }
            val passed = results.count { it.second }
            checksBox.addView(TextView(context).apply {
                text = "$passed / ${results.size} checks passed"
                textSize = 12f
                setTextColor(cyan)
                setPadding(0, dp(context, 9), 0, dp(context, 3))
            })
        }
    }

    private class ReactorView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var angle = 0f
        private val handler = Handler(Looper.getMainLooper())
        private val tick = object : Runnable {
            override fun run() {
                angle = (angle + 2.2f) % 360f
                invalidate()
                handler.postDelayed(this, 16L)
            }
        }

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            handler.post(tick)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.39f

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f
            paint.color = Color.argb(90, 70, 220, 255)
            canvas.drawCircle(cx, cy, radius, paint)

            canvas.save()
            canvas.rotate(angle, cx, cy)
            paint.strokeWidth = 4f
            paint.color = cyan
            canvas.drawArc(cx - radius * 0.88f, cy - radius * 0.88f,
                cx + radius * 0.88f, cy + radius * 0.88f,
                25f, 105f, false, paint)
            paint.strokeWidth = 2f
            canvas.drawArc(cx - radius * 0.72f, cy - radius * 0.72f,
                cx + radius * 0.72f, cy + radius * 0.72f,
                190f, 125f, false, paint)
            canvas.restore()

            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(18, 80, 110)
            canvas.drawCircle(cx, cy, radius * 0.48f, paint)
            paint.color = cyan
            canvas.drawCircle(cx, cy, radius * 0.22f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, radius * 0.09f, paint)

            paint.color = cyan
            paint.strokeWidth = 2f
            paint.style = Paint.Style.STROKE
            for (i in 0 until 8) {
                val a = Math.toRadians((angle + i * 45.0))
                val x1 = cx + cos(a).toFloat() * radius * 0.93f
                val y1 = cy + sin(a).toFloat() * radius * 0.93f
                val x2 = cx + cos(a).toFloat() * radius * 1.05f
                val y2 = cy + sin(a).toFloat() * radius * 1.05f
                canvas.drawLine(x1, y1, x2, y2, paint)
            }
        }

        override fun onDetachedFromWindow() {
            handler.removeCallbacks(tick)
            super.onDetachedFromWindow()
        }
    }
}
