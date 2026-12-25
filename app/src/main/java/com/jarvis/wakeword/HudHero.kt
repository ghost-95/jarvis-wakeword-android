package com.jarvis.wakeword

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class HeroNode(val icon: String, val label: String, val note: String, val color: String, val tap: () -> Unit)

enum class HeroKind { BRAIN, VORTEX, ORB, SPHERE, SHIELD, HELIX, HUB }

/** The animated centrepiece of every HUD screen, with tappable nodes around it. */
class HeroView(context: Context, private val kind: HeroKind, private val nodes: List<HeroNode>, private val centre: String = "") : View(context) {

    var level = 0f
    var busy = false
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private val random = Random(7)
    private val seeds = FloatArray(600) { random.nextFloat() }
    private val spots = ArrayList<Pair<Float, Float>>()
    private var glow: RadialGradient? = null
    private var time = 0f

    private val cyan = Color.rgb(80, 223, 255)

    private fun tint(color: Int, alpha: Int) = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun stroke(color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width * d
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glow = RadialGradient(w / 2f, h / 2f, maxOf(minOf(w, h) * 0.45f, 1f), 0x662AA8E0, 0, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        time = SystemClock.uptimeMillis() / 1000f * if (busy) 2.2f else 1f
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) * 0.27f

        fill(Color.WHITE)
        paint.shader = glow
        canvas.drawCircle(cx, cy, minOf(width, height) * 0.45f, paint)
        paint.shader = null

        // Instrument rings and cross hairs
        for (i in 0..2) {
            stroke(tint(cyan, 60 - i * 14), 1f)
            canvas.drawCircle(cx, cy, r * (1.22f + i * 0.2f), paint)
        }
        stroke(tint(cyan, 130), 2.5f)
        box.set(cx - r * 1.22f, cy - r * 1.22f, cx + r * 1.22f, cy + r * 1.22f)
        canvas.drawArc(box, time * 25 % 360, 70f, false, paint)
        canvas.drawArc(box, (time * 25 + 180) % 360, 40f, false, paint)
        stroke(tint(cyan, 30), 1f)
        canvas.drawLine(0f, cy, width.toFloat(), cy, paint)
        canvas.drawLine(cx, 0f, cx, height.toFloat(), paint)

        when (kind) {
            HeroKind.BRAIN -> brain(canvas, cx, cy, r)
            HeroKind.VORTEX -> vortex(canvas, cx, cy, r)
            HeroKind.ORB -> orb(canvas, cx, cy, r)
            HeroKind.SPHERE -> sphere(canvas, cx, cy, r)
            HeroKind.SHIELD -> shield(canvas, cx, cy, r)
            HeroKind.HELIX -> helix(canvas, cx, cy, r)
            HeroKind.HUB -> hub(canvas, cx, cy, r)
        }
        orbit(canvas, cx, cy)
        postInvalidateDelayed(40)
    }

    private fun brain(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // Folds: wavy rings squeezed into a brain outline
        for (ring in 1..9) {
            path.reset()
            for (step in 0..72) {
                val a = step * 0.0873f
                val wave = 1 + 0.09f * sin(a * (5 + ring % 4) + ring + time)
                val size = r * ring / 9f * wave
                val x = cx + cos(a) * size * 1.25f
                val y = cy + sin(a) * size * if (sin(a) > 0) 0.68f else 0.88f
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke(tint(cyan, 45 + ring * 14), 1f)
            canvas.drawPath(path, paint)
        }
        sparks(canvas, cx, cy, r * 1.15f, r * 0.75f, 130)
    }

    private fun sparks(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, count: Int) {
        for (i in 0 until count) {
            val a = seeds[i] * 6.283f + time * (0.1f + seeds[i + 150] * 0.3f)
            val far = sqrt(seeds[i + 300])
            fill(tint(Color.rgb(200, 240, 255), (120 + 120 * sin(time * 2 + i)).toInt()))
            canvas.drawCircle(cx + cos(a) * rx * far, cy + sin(a) * ry * far, d * (0.6f + seeds[i + 450]), paint)
        }
    }

    private fun vortex(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (arm in 0 until 14) {
            path.reset()
            for (step in 0..40) {
                val t = step / 40f
                val y = cy - r * 1.3f + t * r * 2.6f
                val wide = r * (0.12f + 0.55f * abs(t - 0.5f) + seeds[arm] * 0.2f)
                val x = cx + sin(arm * 0.45f + t * 8f - time * 1.6f) * wide
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke(tint(if (arm % 3 == 0) Color.rgb(181, 138, 255) else cyan, 60 + arm * 9), 0.9f)
            canvas.drawPath(path, paint)
        }
        for (arm in 0 until 5) {
            path.reset()
            for (step in 0..30) {
                val t = step / 30f
                val a = arm * 1.256f + t * 4f + time
                val x = cx + cos(a) * r * 0.8f * t
                val y = cy + sin(a) * r * 0.45f * t
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke(tint(Color.WHITE, 120), 1.4f)
            canvas.drawPath(path, paint)
        }
        sparks(canvas, cx, cy, r * 0.8f, r * 1.2f, 90)
    }

    private fun orb(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // Outlines swell with the microphone level
        for (ring in 1..11) {
            path.reset()
            for (step in 0..90) {
                val a = step * 0.06981f
                val wave = 1 + (0.05f + level * 0.22f) * sin(a * 7 + time * 2 + ring * 0.5f) +
                    0.04f * sin(a * 3 - time)
                val size = r * (0.35f + ring * 0.065f) * wave
                val x = cx + cos(a) * size
                val y = cy + sin(a) * size
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke(tint(if (ring % 2 == 0) Color.rgb(73, 230, 174) else cyan, 40 + ring * 15), 1.1f)
            canvas.drawPath(path, paint)
        }
        // Sound wave across the screen
        path.reset()
        for (step in 0..100) {
            val x = width * step / 100f
            val edge = abs(step - 50) / 50f
            val y = cy + sin(step * 0.6f + time * 5) * d * (3 + level * 28) * edge
            if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke(tint(cyan, 110), 1f)
        canvas.drawPath(path, paint)
    }

    private fun sphere(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        stroke(tint(cyan, 90), 1.2f)
        canvas.drawCircle(cx, cy, r, paint)
        for (i in 0 until 3) {
            val squash = abs(cos(time * 0.4f + i * 1.05f))
            box.set(cx - r * squash, cy - r, cx + r * squash, cy + r)
            stroke(tint(cyan, 70), 0.9f)
            canvas.drawOval(box, paint)
            box.set(cx - r * 1.2f, cy - r * 0.28f * (i + 1) * 0.6f, cx + r * 1.2f, cy + r * 0.28f * (i + 1) * 0.6f)
            stroke(tint(Color.rgb(181, 138, 255), 60), 0.9f)
            canvas.drawOval(box, paint)
        }
        var lastX = cx
        var lastY = cy
        for (i in 0 until 90) {
            val y = 1 - 2 * (i + 0.5f) / 90f
            val wide = sqrt(1 - y * y)
            val a = i * 2.39996f + time * 0.35f
            val x = cx + cos(a) * wide * r
            val py = cy + y * r
            val depth = (sin(a) + 1) / 2
            if (i % 2 == 0) {
                stroke(tint(cyan, (20 + 50 * depth).toInt()), 0.6f)
                canvas.drawLine(lastX, lastY, x, py, paint)
            }
            fill(tint(if (i % 5 == 0) Color.rgb(181, 138, 255) else cyan, (70 + 180 * depth).toInt()))
            canvas.drawCircle(x, py, d * (1f + depth * 2), paint)
            lastX = x
            lastY = py
        }
    }

    private fun shield(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        listOf("#FF647C", "#FFBD58", "#49E6AE").forEachIndexed { i, value ->
            val wide = r * (1.5f - i * 0.33f)
            box.set(cx - wide, cy + r * 0.55f - wide * 0.35f, cx + wide, cy + r * 0.55f + wide * 0.35f)
            stroke(Color.parseColor(value), 2f)
            canvas.drawOval(box, paint)
        }
        stroke(tint(cyan, 90), 1f)
        box.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(box, 160f, 220f, false, paint)
        val s = r * (0.55f + 0.02f * sin(time * 2))
        path.reset()
        path.moveTo(cx, cy - s)
        path.lineTo(cx + s * 0.8f, cy - s * 0.65f)
        path.quadTo(cx + s * 0.75f, cy + s * 0.5f, cx, cy + s)
        path.quadTo(cx - s * 0.75f, cy + s * 0.5f, cx - s * 0.8f, cy - s * 0.65f)
        path.close()
        fill(tint(cyan, 50))
        canvas.drawPath(path, paint)
        stroke(cyan, 2.5f)
        canvas.drawPath(path, paint)
        path.reset()
        path.moveTo(cx - s * 0.5f, cy)
        listOf(-0.2f to 0f, -0.08f to -0.35f, 0.08f to 0.35f, 0.2f to 0f, 0.5f to 0f)
            .forEach { path.lineTo(cx + s * it.first, cy + s * it.second) }
        stroke(Color.WHITE, 2f)
        canvas.drawPath(path, paint)
    }

    private fun helix(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (i in 0..28) {
            val y = cy - r * 1.3f + i * r * 2.6f / 28
            val a = i * 0.42f + time
            val x = sin(a) * r * 0.55f
            stroke(tint(cyan, 60), 1f)
            canvas.drawLine(cx - x, y, cx + x, y, paint)
            fill(cyan)
            canvas.drawCircle(cx + x, y, d * (2 + cos(a)), paint)
            fill(Color.rgb(181, 138, 255))
            canvas.drawCircle(cx - x, y, d * (2 - cos(a)), paint)
        }
        box.set(cx - r, cy - r * 0.25f, cx + r, cy + r * 0.25f)
        stroke(tint(cyan, 90), 1f)
        canvas.drawOval(box, paint)
    }

    private fun hub(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (i in 0 until 8) {
            val a = i * 0.785f + time * 0.1f
            stroke(tint(cyan, 60), 0.8f)
            canvas.drawLine(cx, cy, cx + cos(a) * r, cy + sin(a) * r, paint)
            val b = a + 0.785f
            canvas.drawLine(cx + cos(a) * r, cy + sin(a) * r, cx + cos(b) * r, cy + sin(b) * r, paint)
            fill(tint(cyan, 200))
            canvas.drawCircle(cx + cos(a) * r, cy + sin(a) * r, d * 3, paint)
        }
        fill(Color.rgb(12, 40, 62))
        canvas.drawCircle(cx, cy, r * 0.52f, paint)
        stroke(cyan, 2f)
        canvas.drawCircle(cx, cy, r * 0.52f, paint)
    }

    private fun orbit(canvas: Canvas, cx: Float, cy: Float) {
        spots.clear()
        paint.textAlign = Paint.Align.CENTER
        val rx = width / 2f - 42 * d
        val ry = height / 2f - 42 * d
        nodes.forEachIndexed { i, node ->
            // Even counts are turned so no node sits under the centre label
            val a = -1.5708f + (i + if (nodes.size % 2 == 0) 0.5f else 0f) * 6.283f / nodes.size
            val x = cx + cos(a) * rx
            val y = cy + sin(a) * ry
            spots.add(x to y)
            val color = Color.parseColor(node.color)
            stroke(tint(color, 90), 1f)
            val inner = 0.62f
            canvas.drawLine(x, y, cx + (x - cx) * inner, cy + (y - cy) * inner, paint)
            fill(color)
            canvas.drawCircle(cx + (x - cx) * inner, cy + (y - cy) * inner, 3 * d, paint)
            fill(Color.rgb(10, 28, 44))
            canvas.drawCircle(x, y, 19 * d, paint)
            stroke(color, 1.6f)
            canvas.drawCircle(x, y, (19 + sin(time * 2 + i)) * d, paint)
            fill(color)
            paint.textSize = 17 * d
            canvas.drawText(node.icon, x, y + 6 * d, paint)
            fill(Color.rgb(234, 245, 255))
            paint.textSize = 10 * d
            canvas.drawText(node.label, x, y + 32 * d, paint)
            fill(tint(color, 220))
            paint.textSize = 8 * d
            canvas.drawText(node.note.take(22), x, y + 42 * d, paint)
        }
        if (centre.isNotEmpty()) {
            fill(Color.WHITE)
            paint.textSize = 12 * d
            canvas.drawText(centre.take(24), cx, cy + 4 * d, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val hit = spots.indexOfFirst { hypot(it.first - event.x, it.second - event.y) < 34 * d }
        if (hit < 0) return super.onTouchEvent(event)
        if (event.action == MotionEvent.ACTION_UP) nodes[hit].tap()
        return true
    }
}
