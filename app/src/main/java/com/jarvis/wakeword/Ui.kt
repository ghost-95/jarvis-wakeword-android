package com.jarvis.wakeword

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Colours taken from the design images. */
object Ui {
    const val BG = "#0A1420"
    const val CARD = "#131F2E"
    const val EDGE = "#2A3B4F"
    const val CYAN = "#5FD4F5"
    const val TEXT = "#EAF3FA"
    const val MUTED = "#8497AB"
    const val GREEN = "#54D99B"
    const val AMBER = "#E9B45C"
    const val RED = "#EF7A7A"

    fun color(value: String) = android.graphics.Color.parseColor(value)

    private val cache = HashMap<Int, android.graphics.Bitmap>()
    fun bitmap(context: Context, id: Int) =
        cache.getOrPut(id) { BitmapFactory.decodeResource(context.resources, id) }
}

/** An orb from the design. It breathes slowly and swells with your voice. */
class OrbImage(context: Context, private val art: Int, private val rings: Boolean = true) : View(context) {
    var level = 0f
    var busy = false
    var spin = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Ui.color(Ui.CYAN) }

    override fun onDraw(canvas: Canvas) {
        val picture = Ui.bitmap(context, art)
        val t = SystemClock.uptimeMillis() / 1000.0
        val cx = width / 2f
        val cy = height / 2f
        if (rings) {
            line.strokeWidth = resources.displayMetrics.density
            for (i in 1..3) {
                line.alpha = 55 - i * 12
                canvas.drawCircle(cx, cy, height * (0.34f + i * 0.11f), line)
            }
            line.alpha = 40
            for (side in listOf(-1, 1)) {
                val x = cx + side * width * 0.44f
                canvas.drawLine(x, cy, cx + side * width * 0.5f, cy, line)
                canvas.drawLine(x, cy, cx + side * width * 0.3f, cy - height * 0.4f, line)
                canvas.drawLine(x, cy, cx + side * width * 0.3f, cy + height * 0.4f, line)
                canvas.drawCircle(x, cy, 4 * resources.displayMetrics.density, line)
            }
        }
        val pulse = 1f + (sin(t * if (busy) 6.0 else 1.6) * if (busy) 0.035 else 0.015).toFloat() +
            level.coerceIn(0f, 1f) * 0.08f
        val scale = min(width.toFloat() / picture.width, height.toFloat() / picture.height) * pulse
        val w = picture.width * scale
        val h = picture.height * scale
        canvas.save()
        if (spin) canvas.rotate((t * 24 % 360).toFloat(), cx, cy)
        canvas.drawBitmap(picture, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), paint)
        canvas.restore()
        postInvalidateDelayed(50)
    }
}

/** The five bottom bar icons. */
class TabIcon(context: Context, private val name: String, private val on: Boolean) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Ui.color(if (on) Ui.CYAN else Ui.MUTED)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        c.translate((width - s) / 2, (height - s) / 2)
        pen.strokeWidth = s * 0.065f
        fun l(a: Float, b: Float, d: Float, e: Float) = c.drawLine(a * s, b * s, d * s, e * s, pen)
        fun o(x: Float, y: Float, r: Float) = c.drawCircle(x * s, y * s, r * s, pen)
        when (name) {
            "HOME" -> {
                o(.5f, .5f, .28f)
                c.save(); c.rotate(-25f, .5f * s, .5f * s)
                c.drawOval(RectF(.04f * s, .36f * s, .96f * s, .64f * s), pen); c.restore()
            }
            "AGENTS" -> {
                o(.5f, .5f, .1f)
                for (i in 0..5) {
                    val a = i * PI / 3 - PI / 2
                    val x = .5f + .38f * cos(a).toFloat()
                    val y = .5f + .38f * sin(a).toFloat()
                    l(.5f, .5f, x, y); o(x, y, .08f)
                }
            }
            "TALK" -> listOf(.2f, .5f, .8f, .55f, .3f).forEachIndexed { i, h ->
                val x = .18f + i * .16f
                l(x, .5f - h / 2.4f, x, .5f + h / 2.4f)
            }
            "FINANCE" -> {
                l(.18f, .9f, .18f, .68f); l(.42f, .9f, .42f, .56f); l(.66f, .9f, .66f, .62f); l(.88f, .9f, .88f, .44f)
                l(.12f, .5f, .42f, .26f); l(.42f, .26f, .6f, .38f); l(.6f, .38f, .9f, .1f)
                l(.9f, .1f, .72f, .1f); l(.9f, .1f, .9f, .28f)
            }
            "gear" -> {
                o(.5f, .5f, .14f); o(.5f, .5f, .3f)
                for (i in 0..7) {
                    val a = i * PI / 4
                    l(.5f + .31f * cos(a).toFloat(), .5f + .31f * sin(a).toFloat(),
                        .5f + .43f * cos(a).toFloat(), .5f + .43f * sin(a).toFloat())
                }
            }
            "mic" -> {
                c.drawRoundRect(RectF(.38f * s, .14f * s, .62f * s, .58f * s), .12f * s, .12f * s, pen)
                c.drawArc(RectF(.26f * s, .26f * s, .74f * s, .72f * s), 0f, 180f, false, pen)
                l(.5f, .72f, .5f, .88f)
            }
            "send" -> { l(.14f, .18f, .9f, .5f); l(.9f, .5f, .14f, .82f); l(.14f, .82f, .28f, .5f); l(.28f, .5f, .14f, .18f) }
            "clip" -> {
                c.drawArc(RectF(.3f * s, .12f * s, .7f * s, .46f * s), 180f, 180f, false, pen)
                l(.7f, .29f, .7f, .7f)
                c.drawArc(RectF(.36f * s, .56f * s, .7f * s, .88f * s), 0f, 180f, false, pen)
                l(.36f, .72f, .36f, .34f); l(.3f, .29f, .3f, .34f)
            }
            else -> {
                c.drawArc(RectF(.14f * s, .14f * s, .86f * s, .86f * s), 135f, 290f, false, pen)
                l(.5f, .5f, .7f, .34f); o(.5f, .5f, .06f)
            }
        }
    }
}

/** The moving voice wave. */
class SoundWave(context: Context) : View(context) {
    var level = 0f
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.color(Ui.CYAN); strokeCap = Paint.Cap.ROUND }

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis() / 180.0
        val bars = 61
        val step = width / bars.toFloat()
        pen.strokeWidth = step * 0.35f
        for (i in 0 until bars) {
            val middle = 1f - abs(i - bars / 2) / (bars / 2f)
            val h = height * middle * middle * (0.12f + level.coerceIn(0f, 1f) * 0.8f + 0.1f) *
                abs(sin(t + i * 0.7)).toFloat() + 2
            pen.alpha = (90 + 160 * middle).toInt().coerceAtMost(255)
            val x = step * (i + 0.5f)
            c.drawLine(x, height / 2f - h / 2, x, height / 2f + h / 2, pen)
        }
        postInvalidateDelayed(60)
    }
}

/** A percentage ring. */
class Ring(context: Context, private val part: Float, private val tint: String) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        pen.strokeWidth = s * 0.1f
        val box = RectF(s * .08f, s * .08f, s * .92f, s * .92f)
        pen.color = Ui.color(Ui.EDGE)
        c.drawArc(box, 0f, 360f, false, pen)
        pen.color = Ui.color(tint)
        c.drawArc(box, -90f, 360f * part.coerceIn(0f, 1f), false, pen)
    }
}

/** A filled price line. */
class Chart(context: Context, private val points: List<Float>) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        pen.shader = null
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 1f
        pen.color = Ui.color(Ui.EDGE)
        for (i in 0..3) c.drawLine(0f, height * i / 3f, width.toFloat(), height * i / 3f, pen)
        for (i in 0..8) c.drawLine(width * i / 8f, 0f, width * i / 8f, height.toFloat(), pen)
        if (points.size < 2) return
        val low = points.min()
        val span = (points.max() - low).takeIf { it > 0 } ?: 1f
        val path = Path()
        var x = 0f
        var y = 0f
        points.forEachIndexed { i, value ->
            x = width * 0.97f * i / (points.size - 1)
            y = height * (0.9f - 0.8f * (value - low) / span)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fill = Path(path).apply { lineTo(x, height.toFloat()); lineTo(0f, height.toFloat()); close() }
        pen.style = Paint.Style.FILL
        pen.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0x6654D99B, 0x0054D99B, Shader.TileMode.CLAMP)
        c.drawPath(fill, pen)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 2.5f * resources.displayMetrics.density
        pen.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Ui.color("#5B8CF0"), Ui.color(Ui.GREEN), Shader.TileMode.CLAMP)
        c.drawPath(path, pen)
        pen.shader = null
        pen.style = Paint.Style.FILL
        pen.color = Ui.color(Ui.GREEN)
        c.drawCircle(x, y, 4 * resources.displayMetrics.density, pen)
    }
}

/** The specialists circling the J.A.R.V.I.S. core. */
class OrbitView(context: Context, private val working: String, private val tap: (String) -> Unit) : View(context) {

    private class Node(val name: String, val note: String, val art: Int, val angle: Double, val tint: String)

    private val nodes = listOf(
        Node("XAVIER", "Research & Search", R.drawable.orb_xavier, -90.0, "#7F9BFF"),
        Node("ROCKET", "Coding & Engineering", R.drawable.orb_rocket, -38.6, "#F29A4B"),
        Node("FURY", "Security & Operations", R.drawable.orb_fury, 12.8, "#FF6B6B"),
        Node("VISION", "Vision & Knowledge", R.drawable.orb_vision, 64.2, "#4FD9B9"),
        Node("STRANGE", "Financial Intelligence", R.drawable.orb_strange, 115.6, "#A98BFF"),
        Node("KAREN", "Data & Assist", R.drawable.orb_karen, 167.0, "#E9C95C"),
        Node("FRIDAY", "Voice & Comm", R.drawable.orb_friday, 218.4, "#F0648C")
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val places = HashMap<String, Pair<Float, Float>>()

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * 1.3f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val cx = w / 2
        val cy = height * 0.48f
        val rx = w * 0.34f
        val ry = w * 0.5f
        // Clockwise, one turn a minute. Taken from the clock, so a redraw never makes it jump
        val turned = SystemClock.uptimeMillis() % 60_000L * 360.0 / 60_000.0
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = w * 0.003f
        paint.color = Ui.color(Ui.CYAN)
        for (i in 1..3) {
            paint.alpha = 70 - i * 15
            c.drawCircle(cx, cy, w * (0.19f + i * 0.09f), paint)
        }
        paint.alpha = 90
        for (i in 0 until 16) {
            val a = i * PI / 8
            val far = if (i % 2 == 0) .33f else .27f
            val x = cx + (w * far * cos(a)).toFloat()
            val y = cy + (w * far * sin(a)).toFloat()
            c.drawLine(cx + (w * .2f * cos(a)).toFloat(), cy + (w * .2f * sin(a)).toFloat(), x, y, paint)
            c.drawCircle(x, y, w * .006f, paint)
        }
        val oval = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
        paint.strokeWidth = w * 0.009f
        nodes.forEach { node ->
            paint.color = Ui.color(node.tint)
            paint.alpha = 190
            val start = (node.angle + turned).toFloat() + 15
            c.drawArc(oval, start, 24f, false, paint)
            val end = (start + 24) * PI / 180
            val x = cx + rx * cos(end).toFloat()
            val y = cy + ry * sin(end).toFloat()
            val heading = kotlin.math.atan2(ry * cos(end), -rx * sin(end))
            for (turn in listOf(2.6, -2.6)) c.drawLine(x, y, x + (w * .022f * cos(heading + turn)).toFloat(),
                y + (w * .022f * sin(heading + turn)).toFloat(), paint)
        }
        fun image(art: Int, x: Float, y: Float, r: Float) {
            paint.alpha = 255
            paint.style = Paint.Style.FILL
            c.drawBitmap(Ui.bitmap(context, art), null, RectF(x - r, y - r, x + r, y + r), paint)
        }
        image(R.drawable.orb_core, cx, cy, w * .185f)
        nodes.forEach { node ->
            val a = (node.angle + turned) * PI / 180
            val x = cx + rx * cos(a).toFloat()
            val y = cy + ry * sin(a).toFloat()
            places[node.name] = x to y
            image(node.art, x, y, w * .1f)
            paint.textAlign = Paint.Align.CENTER
            paint.color = Ui.color(Ui.TEXT)
            paint.textSize = w * .037f
            paint.isFakeBoldText = true
            c.drawText(node.name, x, y + w * .13f, paint)
            paint.isFakeBoldText = false
            paint.textSize = w * .028f
            paint.color = Ui.color(Ui.MUTED)
            c.drawText(node.note, x, y + w * .165f, paint)
            val badge = if (node.name == working) "WORKING" else "READY"
            paint.textSize = w * .022f
            paint.color = Ui.color(node.tint)
            c.drawText(badge, x, y - w * .11f, paint)
        }
        postInvalidateDelayed(33)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val w = width.toFloat()
            val hit = places.entries.firstOrNull { hypot(event.x - it.value.first, event.y - it.value.second) < w * .13f }
            if (hit != null) tap(hit.key)
            else if (hypot(event.x - w / 2, event.y - height * .48f) < w * .19f) tap("JARVIS")
        }
        return true
    }
}
