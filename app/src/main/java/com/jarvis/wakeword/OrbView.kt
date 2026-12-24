package com.jarvis.wakeword

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Particle sphere. Still when idle, moves while listening, thinking or speaking. */
class OrbView(context: Context) : View(context), Choreographer.FrameCallback {

    private val count = 1400
    private val base = FloatArray(count * 3)
    // Three depth layers: far (dim) to near (bright)
    private val layers = Array(3) { FloatArray(count * 2) }
    private val filled = IntArray(3)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    private var state = WakeWordService.STATE_STANDBY
    private var level = 0f
    private var smooth = 0f
    private var time = 0f
    private var eased = 0.06f
    private var lastFrame = 0L
    private var running = false

    var tint = Color.rgb(60, 220, 230)
        set(value) {
            field = value
            buildGlow()
            invalidate()
        }

    init {
        // Even spread of points over a sphere (golden angle)
        for (i in 0 until count) {
            val y = 1f - 2f * (i + 0.5f) / count
            val r = sqrt(1f - y * y)
            val a = i * 2.39996f
            base[i * 3] = cos(a) * r
            base[i * 3 + 1] = y
            base[i * 3 + 2] = sin(a) * r
        }
    }

    private val moving
        get() = state == WakeWordService.STATE_LISTENING ||
            state == WakeWordService.STATE_THINKING ||
            state == WakeWordService.STATE_SPEAKING

    fun setMode(newState: String, newLevel: Float = 0f) {
        state = newState
        level = newLevel.coerceIn(0f, 1f)
        // Keeps drawing after speech ends until the shape settles
        start()
        invalidate()
    }

    private fun start() {
        if (running || !isAttachedToWindow) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(now: Long) {
        if (!running) return
        val step = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceAtMost(0.05f)
        lastFrame = now
        time += step * if (state == WakeWordService.STATE_THINKING) 2.2f else 1f
        smooth += (level - smooth) * 0.12f
        eased += (targetWave() - eased) * 0.07f
        if (!moving && kotlin.math.abs(eased - targetWave()) < 0.003f) {
            invalidate()
            stop()
            return
        }
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (moving) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = buildGlow()

    private fun buildGlow() {
        if (width == 0 || height == 0) return
        glow.shader = RadialGradient(
            width / 2f, height / 2f, minOf(width, height) / 2f,
            intArrayOf((tint and 0x00FFFFFF) or (70 shl 24), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
    }

    private fun targetWave() = when (state) {
        WakeWordService.STATE_LISTENING -> 0.08f + smooth * 0.22f
        WakeWordService.STATE_THINKING -> 0.20f
        WakeWordService.STATE_SPEAKING -> 0.14f + 0.05f * sin(time * 5f)
        else -> 0.06f
    }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private fun drawRings(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        ring.color = tint
        ring.strokeWidth = density
        ring.alpha = 60
        val outer = size * 0.48f
        canvas.drawCircle(cx, cy, outer, ring)
        for (tick in 0 until 72) {
            val angle = tick * 0.08727f
            val inner = outer - density * if (tick % 6 == 0) 6f else 3f
            canvas.drawLine(
                cx + cos(angle) * inner, cy + sin(angle) * inner,
                cx + cos(angle) * outer, cy + sin(angle) * outer, ring
            )
        }
        ring.alpha = 180
        ring.strokeWidth = density * 2
        val r = size * 0.44f
        val turn = time * 40f
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, turn, 70f, false, ring)
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, turn + 180f, 40f, false, ring)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val size = minOf(width, height).toFloat()
        val wave = eased
        val radius = size * 0.31f
        canvas.drawCircle(cx, cy, size / 2f, glow)
        drawRings(canvas, cx, cy, size)

        filled.fill(0)
        val spin = time * 0.45f
        val cosSpin = cos(spin)
        val sinSpin = sin(spin)
        for (i in 0 until count) {
            val x = base[i * 3]
            val y = base[i * 3 + 1]
            val z = base[i * 3 + 2]
            // Overlapping waves give the smoke-like folding shape
            val bend = 1f + wave * (sin(3.1f * x + time * 1.7f) +
                sin(4.3f * y - time * 1.3f) * cos(3.7f * z + time))
            val rx = (x * cosSpin - z * sinSpin) * bend
            val rz = (x * sinSpin + z * cosSpin) * bend
            val layer = if (rz < -0.35f) 0 else if (rz < 0.35f) 1 else 2
            val n = filled[layer]
            layers[layer][n] = cx + rx * radius
            layers[layer][n + 1] = cy + y * bend * radius
            filled[layer] = n + 2
        }
        for (layer in 0..2) {
            dot.color = tint
            dot.alpha = 70 + layer * 85
            dot.strokeWidth = density * (1.1f + layer * 0.6f)
            canvas.drawPoints(layers[layer], 0, filled[layer], dot)
        }
    }
}
