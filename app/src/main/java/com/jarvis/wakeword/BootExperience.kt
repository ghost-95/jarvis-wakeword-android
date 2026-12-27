package com.jarvis.wakeword

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object BootExperience {

    private const val BG = 0xFF05090E.toInt()
    private const val CYAN = 0xFF55DFFF.toInt()
    private const val BLUE = 0xFF168DCE.toInt()

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun greeting(): String {
        return when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning, Sir."
            in 12..16 -> "Good afternoon, Sir."
            in 17..21 -> "Good evening, Sir."
            else -> "Working late, Sir?"
        }
    }

    fun show(context: Context, tts: TextToSpeech?) {
        val dialog = Dialog(context, android.R.style.Theme_Material_NoActionBar)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 12))
        }

        val reactorSize = minOf(
            dp(context, 250),
            (context.resources.displayMetrics.widthPixels * 0.82f).toInt()
        )

        val reactor = ReactorView(context)
        root.addView(
            reactor,
            LinearLayout.LayoutParams(reactorSize, reactorSize).apply {
                gravity = Gravity.CENTER
            }
        )

        val hello = TextView(context).apply {
            text = greeting()
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            letterSpacing = 0.025f
            typeface = android.graphics.Typeface.create(
                "sans-serif-medium",
                android.graphics.Typeface.NORMAL
            )
            setPadding(0, dp(context, 24), 0, 0)
        }
        root.addView(hello)

        fun enterDashboard() {
            if (!dialog.isShowing) return
            dialog.dismiss()
            runCatching {
                context.startActivity(Intent(context, HudActivity::class.java))
            }
        }

        // Only a deliberate screen tap dismisses the boot experience.
        root.setOnClickListener { enterDashboard() }
        reactor.setOnClickListener { enterDashboard() }
        hello.setOnClickListener { enterDashboard() }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        dialog.show()
        dialog.window?.apply {
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            decorView.systemUiVisibility =
                (View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }

        playStartupSound()

        Handler(Looper.getMainLooper()).postDelayed({
            if (dialog.isShowing) {
                val words = greeting()
                val phone = {
                    runCatching {
                        Voices.apply(context, tts)
                        tts?.speak(words, TextToSpeech.QUEUE_ADD, null, "jarvis_boot_greeting")
                    }
                    Unit
                }
                if (Providers.voiceReady(context)) Providers.speak(context, words, {}, phone) else phone()
            }
        }, 1600L)
    }

    /**
     * Original synthesized reactor-style startup sound.
     * No external audio file or movie recording required.
     */
    private fun playStartupSound() {
        runCatching {
            val sampleRate = 44100
            val duration = 2.4
            val count = (sampleRate * duration).toInt()
            val samples = ShortArray(count)

            for (i in 0 until count) {
                val t = i.toDouble() / sampleRate
                val progress = t / duration

                val frequency = 48.0 + 90.0 * progress
                val phase = 2.0 * PI * (
                    48.0 * t + 45.0 * t * t / duration
                )

                val pulse = 0.72 + 0.28 * sin(2.0 * PI * 2.2 * t)
                val attack = (progress / 0.10).coerceIn(0.0, 1.0)
                val release = ((1.0 - progress) / 0.20).coerceIn(0.0, 1.0)
                val envelope = attack * release

                val mechanical =
                    sin(phase) * 0.48 +
                    sin(phase * 2.01) * 0.20 +
                    sin(phase * 3.02) * 0.10 +
                    sin(2.0 * PI * 720.0 * t) * 0.045

                val value = mechanical * pulse * envelope * 0.72
                samples[i] = (value * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()

            track.write(samples, 0, samples.size)
            track.play()

            Handler(Looper.getMainLooper()).postDelayed({
                runCatching {
                    track.stop()
                    track.release()
                }
            }, 2800L)
        }
    }

    private class ReactorView(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var angle = 0f
        private var pulse = 0f

        private val handler = Handler(Looper.getMainLooper())

        private val animation = object : Runnable {
            override fun run() {
                angle = (angle + 1.8f) % 360f
                pulse += 0.045f
                invalidate()
                handler.postDelayed(this, 16L)
            }
        }

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            handler.post(animation)
        }

        private fun circle(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            color: Int,
            width: Float
        ) {
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width
            paint.color = color
            paint.clearShadowLayer()
            canvas.drawCircle(cx, cy, radius, paint)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) * 0.46f
            val glow = (0.65f + 0.35f * sin(pulse)).coerceIn(0.3f, 1f)

            // Outer energy glow.
            paint.style = Paint.Style.FILL
            paint.color = Color.TRANSPARENT
            paint.setShadowLayer(r * 0.16f, 0f, 0f, CYAN)
            canvas.drawCircle(cx, cy, r * 0.78f, paint)
            paint.clearShadowLayer()

            // Outer machined housing.
            circle(canvas, cx, cy, r * 0.96f, 0xFF657987.toInt(), r * 0.045f)
            circle(canvas, cx, cy, r * 0.89f, 0xFF263B49.toInt(), r * 0.025f)
            circle(canvas, cx, cy, r * 0.82f, 0xFF8295A0.toInt(), r * 0.012f)

            // Fixed outer radial markings.
            for (i in 0 until 36) {
                val a = Math.toRadians(i * 10.0)
                val long = i % 3 == 0
                val inner = if (long) 0.83f else 0.86f
                val outer = if (long) 0.94f else 0.91f

                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (long) r * 0.018f else r * 0.009f
                paint.color = if (long) CYAN else 0xFF728995.toInt()

                canvas.drawLine(
                    cx + cos(a).toFloat() * r * inner,
                    cy + sin(a).toFloat() * r * inner,
                    cx + cos(a).toFloat() * r * outer,
                    cy + sin(a).toFloat() * r * outer,
                    paint
                )
            }

            // Rotating turbine assembly.
            canvas.save()
            canvas.rotate(angle, cx, cy)

            circle(canvas, cx, cy, r * 0.75f, 0xFF9BAAB1.toInt(), r * 0.025f)
            circle(canvas, cx, cy, r * 0.67f, CYAN, r * 0.012f)

            for (i in 0 until 12) {
                val a = Math.toRadians(i * 30.0)
                val a2 = Math.toRadians(i * 30.0 + 13.0)

                val path = Path().apply {
                    moveTo(
                        cx + cos(a).toFloat() * r * 0.28f,
                        cy + sin(a).toFloat() * r * 0.28f
                    )
                    lineTo(
                        cx + cos(a).toFloat() * r * 0.66f,
                        cy + sin(a).toFloat() * r * 0.66f
                    )
                    lineTo(
                        cx + cos(a2).toFloat() * r * 0.59f,
                        cy + sin(a2).toFloat() * r * 0.59f
                    )
                    close()
                }

                paint.style = Paint.Style.FILL
                paint.color = if (i % 2 == 0) {
                    0xFF526B79.toInt()
                } else {
                    0xFF263E4C.toInt()
                }
                canvas.drawPath(path, paint)

                paint.style = Paint.Style.STROKE
                paint.strokeWidth = r * 0.009f
                paint.color = 0xFF9CB5C1.toInt()
                canvas.drawPath(path, paint)
            }

            // Rotating energy arcs.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.035f
            paint.color = CYAN
            paint.setShadowLayer(r * 0.09f, 0f, 0f, BLUE)

            rect.set(
                cx - r * 0.59f, cy - r * 0.59f,
                cx + r * 0.59f, cy + r * 0.59f
            )
            canvas.drawArc(rect, 20f, 100f, false, paint)
            canvas.drawArc(rect, 200f, 100f, false, paint)
            paint.clearShadowLayer()

            canvas.restore()

            // Inner reactor chamber.
            circle(canvas, cx, cy, r * 0.43f, 0xFFB5C6CD.toInt(), r * 0.035f)
            circle(canvas, cx, cy, r * 0.36f, CYAN, r * 0.018f)

            // Bright central energy core.
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, r * 0.34f,
                intArrayOf(
                    Color.WHITE,
                    0xFFB9F5FF.toInt(),
                    CYAN,
                    0xFF126AAB.toInt(),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.22f, 0.48f, 0.76f, 1f),
                Shader.TileMode.CLAMP
            )
            paint.setShadowLayer(r * 0.15f * glow, 0f, 0f, CYAN)
            canvas.drawCircle(cx, cy, r * 0.34f, paint)
            paint.shader = null
            paint.clearShadowLayer()

            // Central illuminated lens.
            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, r * 0.105f, paint)

            paint.color = 0xFFB8F6FF.toInt()
            canvas.drawCircle(cx, cy, r * 0.17f, paint.apply {
                alpha = 90
            })
            paint.alpha = 255

            // Metal fastening bolts.
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0 + 22.5)
                val bx = cx + cos(a).toFloat() * r * 0.91f
                val by = cy + sin(a).toFloat() * r * 0.91f

                paint.style = Paint.Style.FILL
                paint.color = 0xFF9EADB5.toInt()
                canvas.drawCircle(bx, by, r * 0.027f, paint)

                paint.style = Paint.Style.STROKE
                paint.strokeWidth = r * 0.008f
                paint.color = 0xFF263B46.toInt()
                canvas.drawCircle(bx, by, r * 0.027f, paint)
            }
        }

        override fun onDetachedFromWindow() {
            handler.removeCallbacks(animation)
            super.onDetachedFromWindow()
        }
    }
}
