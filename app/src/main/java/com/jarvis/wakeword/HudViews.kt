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
    val label: String,
    val color: Int
)

/**
 * HOME tab centerpiece: spinning holographic brain + 7 orbiting agent nodes.
 */
class OrbitalBrainView(context: Context) : View(context) {
    val agents = listOf(
        CoreAgent("core", "JARVIS • CORE", Color.parseColor("#38E8FF")),
        CoreAgent("friday", "FRIDAY • INTEL", Color.parseColor("#34D399")),
        CoreAgent("oracle", "ORACLE • WORKFLOW", Color.parseColor("#2DD4BF")),
        CoreAgent("ultron", "ULTRON • SECURITY", Color.parseColor("#F97316")),
        CoreAgent("strange", "DR. STRANGE • DIAGNOSTICS", Color.parseColor("#A855F7")),
        CoreAgent("herald", "HERALD • COMMS", Color.parseColor("#818CF8")),
        CoreAgent("steve", "STEVE • BUILD", Color.parseColor("#38BDF8"))
    )

    var onAgentTap: ((CoreAgent) -> Unit)? = null
    private var angle = 0f
    private var pulse = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CFE8F3")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val nodeCenters = mutableListOf<Pair<PointF, CoreAgent>>()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 18000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            pulse = sin(Math.toRadians((angle * 4f).toDouble())).toFloat()
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val minDim = min(width, height).toFloat()
        val orbitR = minDim * 0.36f
        val coreR = minDim * 0.16f

        // Outer HUD tick ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(60, 56, 232, 255)
        canvas.drawCircle(cx, cy, orbitR * 1.18f, paint)
        canvas.drawCircle(cx, cy, orbitR, paint)

        for (i in 0 until 72) {
            val a = Math.toRadians((i * 5f + angle * 0.25f).toDouble())
            val r1 = orbitR * 1.12f
            val r2 = if (i % 6 == 0) orbitR * 1.21f else orbitR * 1.16f
            canvas.drawLine(
                cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat(),
                cx + (cos(a) * r2).toFloat(), cy + (sin(a) * r2).toFloat(),
                paint
            )
        }

        // Rotating orbital ellipses around the brain core
        canvas.save()
        canvas.translate(cx, cy)
        paint.strokeWidth = 2.2f
        for (k in 0 until 3) {
            canvas.save()
            canvas.rotate(angle * (if (k % 2 == 0) 1f else -1f) + k * 60f)
            paint.color = Color.argb(110, 56, 232, 255)
            val rx = coreR * (1.28f + pulse * 0.05f)
            val ry = coreR * 0.58f
            canvas.drawOval(-rx, -ry, rx, ry, paint)
            canvas.restore()
        }
        canvas.restore()

        // Glowing central brain core
        val glow = RadialGradient(
            cx, cy, coreR * 1.35f,
            intArrayOf(
                Color.argb(190, 56, 232, 255),
                Color.argb(75, 14, 165, 233),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        paint.shader = glow
        canvas.drawCircle(cx, cy, coreR * 1.35f, paint)
        paint.shader = null

        // Neural node lattice inside the core
        paint.color = Color.argb(210, 186, 246, 255)
        paint.strokeWidth = 1.5f
        val pts = (0 until 14).map { idx ->
            val a = Math.toRadians((idx * (360f / 14f) + angle * 0.8f).toDouble())
            val rr = coreR * (0.35f + 0.35f * sin(idx * 1.7 + angle * 0.03).toFloat().absoluteValue)
            PointF(cx + (cos(a) * rr).toFloat(), cy + (sin(a) * rr).toFloat())
        }
        for (i in pts.indices) {
            val p1 = pts[i]
            val p2 = pts[(i + 3) % pts.size]
            canvas.drawLine(p1.x, p1.y, p2.x, p2.y, paint)
            canvas.drawCircle(p1.x, p1.y, 3.5f, paint)
        }

        // 7 orbiting agent nodes
        nodeCenters.clear()
        val nodeR = minDim * 0.068f
        textPaint.textSize = minDim * 0.024f

        agents.forEachIndexed { i, agent ->
            val deg = -90f + (i * (360f / agents.size)) + angle * 0.35f
            val rad = Math.toRadians(deg.toDouble())
            val nx = cx + (cos(rad) * orbitR).toFloat()
            val ny = cy + (sin(rad) * orbitR).toFloat()
            nodeCenters.add(PointF(nx, ny) to agent)

            paint.style = Paint.Style.FILL
            paint.color = Color.argb(38, Color.red(agent.color), Color.green(agent.color), Color.blue(agent.color))
            canvas.drawCircle(nx, ny, nodeR * 1.2f, paint)

            paint.color = Color.parseColor("#081421")
            canvas.drawCircle(nx, ny, nodeR, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = agent.color
            canvas.drawCircle(nx, ny, nodeR, paint)

            paint.strokeWidth = 1.5f
            paint.color = Color.argb(140, Color.red(agent.color), Color.green(agent.color), Color.blue(agent.color))
            canvas.drawCircle(nx, ny, nodeR * 0.62f, paint)

            // Minimal agent label below node
            canvas.drawText(agent.label.substringBefore(" •"), nx, ny + nodeR + textPaint.textSize * 1.15f, textPaint)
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

/**
 * VORTEX tab centerpiece: rotating spiral particle stream.
 */
class VortexView(context: Context) : View(context) {
    private var spin = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 12000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            spin = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxR = min(width, height) * 0.44f

        paint.style = Paint.Style.FILL
        for (arm in 0 until 6) {
            for (step in 1..28) {
                val t = step / 28f
                val r = t * maxR
                val a = Math.toRadians((arm * 60f + t * 210f - spin).toDouble())
                val x = cx + (cos(a) * r).toFloat()
                val y = cy + (sin(a) * r).toFloat()
                paint.color = Color.argb(((1f - t * 0.65f) * 220).toInt(), 56, 232, 255)
                canvas.drawCircle(x, y, 2.2f + (1f - t) * 3.8f, paint)
            }
        }
    }
}

/**
 * Minimal animated live audio spectrum line.
 */
class SpectrumWaveView(context: Context) : View(context) {
    private var phase = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38E8FF")
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val path = Path()
    private val anim = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 1800L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val cy = height / 2f
        val maxAmp = height * 0.36f
        path.reset()
        var x = 0f
        while (x <= w) {
            val n = x / w
            val env = sin(n * Math.PI).toFloat()
            val y = cy + sin(n * 18f + phase).toFloat() * maxAmp * env
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += 8f
        }
        canvas.drawPath(path, paint)
    }
}

/**
 * FINANCIAL INTEL tab radar graphic.
 */
class IntelRadarView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.42f

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(90, 56, 232, 255)
        for (k in 1..4) canvas.drawCircle(cx, cy, r * k / 4f, paint)
        canvas.drawLine(cx - r, cy, cx + r, cy, paint)
        canvas.drawLine(cx, cy - r, cx, cy + r, paint)

        val line = Path()
        val vals = listOf(0.25f, 0.52f, 0.38f, 0.72f, 0.48f, 0.85f)
        vals.forEachIndexed { i, v ->
            val px = cx - r + (2f * r * i / (vals.size - 1))
            val py = cy + r * 0.55f - r * v
            if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
        }
        paint.color = Color.parseColor("#34D399")
        paint.strokeWidth = 4f
        canvas.drawPath(line, paint)
    }
}
