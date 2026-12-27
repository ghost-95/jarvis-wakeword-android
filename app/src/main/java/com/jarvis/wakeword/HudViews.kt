package com.jarvis.wakeword

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*

data class CoreAgent(
    val id: String,
    val name: String,
    val role: String,
    val color: Int,
    var status: String = "CHECKING..."
)

class OrbitalBrainView(context: Context) : View(context) {
    val agents = mutableListOf(
        CoreAgent("jarvis", "JARVIS", "COMMAND", Color.parseColor("#38E8FF")),
        CoreAgent("friday", "FRIDAY", "REPORT", Color.parseColor("#34D399")),
        CoreAgent("oracle", "ORACLE", "DECISIONS", Color.parseColor("#2DD4BF")),
        CoreAgent("ultron", "ULTRON", "LOCKDOWN", Color.parseColor("#EF4444")),
        CoreAgent("strange", "STRANGE", "DIAGNOSTICS", Color.parseColor("#A855F7")),
        CoreAgent("herald", "HERALD", "COMMS", Color.parseColor("#818CF8")),
        CoreAgent("steve", "STEVE", "BUILD", Color.parseColor("#38BDF8"))
    )

    var onAgentTap: ((CoreAgent) -> Unit)? = null
    var spinSpeedMultiplier: Float = 1f
    var wakePhase: Boolean = true
    private var angle = 0f
    private var pulse = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D8F3FF")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val nodeCenters = mutableListOf<Pair<PointF, CoreAgent>>()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 14000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = (it.animatedValue as Float) * spinSpeedMultiplier
            pulse = sin(Math.toRadians((angle * 4f).toDouble())).toFloat()
            invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val minDim = min(width, height).toFloat()
        val coreR = minDim * if (wakePhase) 0.24f else 0.16f
        val orbitR = minDim * 0.36f

        paint.style = Paint.Style.STROKE
        paint.color = Color.argb(140, 56, 232, 255)
        paint.strokeWidth = 4f
        canvas.drawCircle(cx, cy, coreR, paint)
        canvas.drawCircle(cx, cy, coreR * 0.72f, paint)

        for (i in 0 until 12) {
            val start = i * 30f + angle * 0.6f
            paint.strokeWidth = if (i % 2 == 0) 8f else 4f
            canvas.drawArc(
                cx - coreR * 1.15f, cy - coreR * 1.15f,
                cx + coreR * 1.15f, cy + coreR * 1.15f,
                start, 16f, false, paint
            )
        }

        val glow = RadialGradient(
            cx, cy, coreR * 1.35f,
            intArrayOf(Color.argb(190, 56, 232, 255), Color.argb(65, 14, 165, 233), Color.TRANSPARENT),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        paint.shader = glow
        canvas.drawCircle(cx, cy, coreR * 1.35f, paint)
        paint.shader = null

        if (wakePhase) return

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f
        paint.color = Color.argb(65, 56, 232, 255)
        canvas.drawCircle(cx, cy, orbitR, paint)

        nodeCenters.clear()
        val nodeR = minDim * 0.062f
        textPaint.textSize = minDim * 0.022f

        agents.forEachIndexed { i, agent ->
            val deg = -90f + (i * (360f / agents.size)) + angle * 0.25f
            val rad = Math.toRadians(deg.toDouble())
            val nx = cx + (cos(rad) * orbitR).toFloat()
            val ny = cy + (sin(rad) * orbitR).toFloat()
            nodeCenters.add(PointF(nx, ny) to agent)

            val ring = if (agent.status == "ONLINE") agent.color else Color.parseColor("#F59E0B")
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#081624")
            canvas.drawCircle(nx, ny, nodeR, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = ring
            canvas.drawCircle(nx, ny, nodeR, paint)

            canvas.drawText(agent.name, nx, ny + nodeR + textPaint.textSize * 1.2f, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val hit = nodeCenters.firstOrNull { (pt, _) ->
                hypot(event.x - pt.x, event.y - pt.y) <= min(width, height) * 0.095f
            }
            if (hit != null) {
                onAgentTap?.invoke(hit.second)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

class UltronLockCurtainView(context: Context) : View(context) {
    private var tick = 0f
    private val cols = 28
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 26f
    }
    private val anim = ValueAnimator.ofFloat(0f, 1000f).apply {
        duration = 6000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            tick = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#090406"))
        val colW = width.toFloat() / cols
        for (c in 0 until cols) {
            val head = ((tick * 18f + c * 97f) % (height + 260f)) - 120f
            for (k in 0..8) {
                val alpha = ((1f - k / 9f) * 220).toInt().coerceIn(20, 230)
                paint.color = Color.argb(alpha, 239, 68, 68)
                val ch = if ((c + k) % 2 == 0) "1" else "0"
                canvas.drawText(ch, c * colW + 4f, head - k * 24f, paint)
            }
        }
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 54f
        paint.color = Color.parseColor("#FCA5A5")
        canvas.drawText("LOCK", width / 2f, height / 2f, paint)
    }
}

class SpectrumWaveView(context: Context) : View(context) {
    private var phase = 0f
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38E8FF")
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val anim = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val cy = height / 2f
        val amp = height * 0.34f
        path.reset()
        var x = 0f
        while (x <= w) {
            val n = x / w
            val y = cy + sin(n * 18f + phase).toFloat() * amp * sin(n * Math.PI).toFloat()
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += 8f
        }
        canvas.drawPath(path, paint)
    }
}
