package com.jarvis.wakeword

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Width of the screen in the design images. Every size below is measured on them. */
const val DESIGN_WIDTH = 556f

fun argb(value: String, alpha: Int = 255): Int {
    val c = Color.parseColor(value)
    return Color.argb(alpha.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}

/** Text placed on the artwork. Coordinates are those of the design image. align: -1 left, 0 centre, 1 right. */
class ArtLabel(
    val x: Float, val y: Float, val text: String, val color: String = "#EAF5FF",
    val size: Float = 13f, val align: Int = 0, val bold: Boolean = false, val box: Boolean = false
)

class ArtSpot(val x: Float, val y: Float, val radius: Float, val tap: () -> Unit)

/** The artwork of a design screen with live labels, a slow glow, drifting light and tap targets. */
class ArtView(
    context: Context,
    image: Int,
    private val left: Float,
    private val top: Float,
    private val right: Float,
    private val bottom: Float,
    private val labels: List<ArtLabel> = emptyList(),
    private val spots: List<ArtSpot> = emptyList(),
    private val coreX: Float = (left + right) / 2,
    private val coreY: Float = (top + bottom) / 2,
    private val coreRadius: Float = 0f
) : View(context) {

    var busy = false
    var level = 0f
    private val art: Bitmap = cache.getOrPut(image) { BitmapFactory.decodeResource(resources, image) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val dest = RectF()
    private val oval = RectF()
    private val random = Random(11)
    private val seeds = FloatArray(160) { random.nextFloat() }
    private var glow: RadialGradient? = null
    private var k = 1f

    companion object {
        private val cache = HashMap<Int, Bitmap>()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w * (bottom - top) / (right - left)).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        k = w / (right - left)
        dest.set(0f, 0f, w.toFloat(), h.toFloat())
        glow = RadialGradient(
            (coreX - left) * k, (coreY - top) * k, maxOf(coreRadius * k, w * 0.2f),
            argb("#3CC8FF", 110), 0, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f * if (busy) 2.4f else 1f
        val cx = (coreX - left) * k
        val cy = (coreY - top) * k
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        canvas.drawBitmap(art, null, dest, paint)

        paint.xfermode = add
        paint.shader = glow
        paint.alpha = (45 + 40 * sin(time * 1.6f) + level * 120).toInt().coerceIn(0, 200)
        canvas.drawCircle(cx, cy, maxOf(coreRadius * k, width * 0.2f), paint)
        paint.shader = null

        if (coreRadius > 0) {
            val r = coreRadius * k * (1 + level * 0.08f)
            oval.set(cx - r, cy - r, cx + r, cy + r)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f * k
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = argb("#7DEBFF", 170)
            canvas.drawArc(oval, time * 24 % 360, 46f, false, paint)
            paint.color = argb("#7DEBFF", 90)
            canvas.drawArc(oval, (-time * 17 + 180) % 360, 70f, false, paint)
            paint.style = Paint.Style.FILL
        }
        for (i in 0 until 40) {
            val x = (seeds[i] * width + time * (4 + seeds[i + 40] * 14) * k) % width
            val y = seeds[i + 80] * height + sin(time + i) * 3 * k
            paint.color = argb("#BFEFFF", (90 + 90 * sin(time * 2 + i * 1.7f)).toInt())
            canvas.drawCircle(x, y, (0.6f + seeds[i + 120]) * k, paint)
        }
        paint.xfermode = null
        labels.forEach { label(canvas, it) }
        postInvalidateDelayed(40)
    }

    private fun label(canvas: Canvas, item: ArtLabel) {
        paint.style = Paint.Style.FILL
        paint.typeface = Typeface.create("sans-serif-condensed", if (item.bold) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = item.size * k * 1.16f
        paint.textAlign = Paint.Align.LEFT
        val lines = item.text.split("\n")
        val widest = lines.maxOf { paint.measureText(it) }
        val line = item.size * 1.30f * k
        var x = (item.x - left) * k - when (item.align) { 0 -> widest / 2; 1 -> widest; else -> 0f }
        x = x.coerceIn(4 * k, maxOf(4 * k, width - widest - 4 * k))
        val y = (item.y - top) * k
        if (item.box) {
            oval.set(x - 9 * k, y - item.size * k - 6 * k, x + widest + 9 * k, y + (lines.size - 1) * line + 8 * k)
            paint.color = argb("#0C1C2B", 240)
            canvas.drawRoundRect(oval, 7 * k, 7 * k, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = k
            paint.color = argb("#3E6C86", 210)
            canvas.drawRoundRect(oval, 7 * k, 7 * k, paint)
            paint.style = Paint.Style.FILL
        }
        paint.setShadowLayer(6 * k, 0f, 0f, Color.BLACK)
        lines.forEachIndexed { i, words ->
            paint.color = argb(item.color)
            val shift = if (item.align == 0) (widest - paint.measureText(words)) / 2
                else if (item.align == 1) widest - paint.measureText(words) else 0f
            canvas.drawText(words, x + shift, y + i * line, paint)
        }
        paint.clearShadowLayer()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x / k + left
        val y = event.y / k + top
        val spot = spots.firstOrNull { hypot(x - it.x, y - it.y) <= it.radius }
        if (event.action == MotionEvent.ACTION_UP) {
            if (spot != null) spot.tap() else performClick()
        }
        return spot != null || isClickable
    }
}

class GraphNode(
    val x: Float, val y: Float, val radius: Float, val color: String,
    val icon: String, val label: String, val parent: Int = -1, val note: String = "", val tap: () -> Unit
)

/** Glowing node network on instrument rings, as in the finance and knowledge graph screens. */
class NetView(context: Context, private val tall: Float, private val nodes: List<GraphNode>) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var k = 1f

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w * tall / DESIGN_WIDTH).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        k = width / DESIGN_WIDTH
        val time = SystemClock.uptimeMillis() / 1000f
        val cx = 278f
        val cy = tall / 2
        canvas.save()
        canvas.scale(k, k)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = argb("#4C7A99", 38)
        var g = 20f
        while (g < DESIGN_WIDTH) { canvas.drawLine(g, 0f, g, tall, paint); g += 43f }
        g = 20f
        while (g < tall) { canvas.drawLine(0f, g, DESIGN_WIDTH, g, paint); g += 43f }
        for ((i, r) in listOf(0.22f, 0.33f, 0.45f).withIndex()) {
            paint.color = argb("#6FB8DD", 80 - i * 18)
            canvas.drawCircle(cx, cy, tall * r, paint)
        }
        box.set(cx - tall * 0.4f, cy - tall * 0.4f, cx + tall * 0.4f, cy + tall * 0.4f)
        paint.strokeWidth = 3f
        paint.color = argb("#8FD8FF", 110)
        canvas.drawArc(box, time * 12 % 360, 40f, false, paint)
        canvas.drawArc(box, (time * 12 + 190) % 360, 25f, false, paint)

        val root = nodes.firstOrNull() ?: return run { canvas.restore() }
        nodes.drop(1).forEachIndexed { i, node ->
            val to = nodes.getOrNull(node.parent) ?: root
            paint.strokeWidth = 4f
            paint.color = argb(node.color, 45)
            canvas.drawLine(to.x, to.y, node.x, node.y, paint)
            paint.strokeWidth = 1.4f
            paint.color = argb(node.color, 220)
            canvas.drawLine(to.x, to.y, node.x, node.y, paint)
            val t = (time * 0.35f + i * 0.27f) % 1f
            paint.style = Paint.Style.FILL
            paint.color = argb("#FFFFFF", 220)
            canvas.drawCircle(node.x + (to.x - node.x) * t, node.y + (to.y - node.y) * t, 2.4f, paint)
            paint.style = Paint.Style.STROKE
        }
        nodes.forEachIndexed { i, node ->
            val r = node.radius * if (i == 0) 1 + 0.03f * sin(time * 2) else 1f
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(node.x, node.y, r * 2f, argb(node.color, 120), 0, Shader.TileMode.CLAMP)
            canvas.drawCircle(node.x, node.y, r * 2f, paint)
            paint.shader = null
            paint.color = argb("#0A1B2B")
            canvas.drawCircle(node.x, node.y, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.4f
            paint.color = argb(node.color)
            canvas.drawCircle(node.x, node.y, r, paint)
            paint.style = Paint.Style.FILL
            if (node.icon.isNotEmpty()) HudIcon.draw(canvas, paint, node.icon, node.x, node.y, r * 1.1f, argb(node.color))
            paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            paint.textAlign = Paint.Align.CENTER
            paint.color = argb("#EAF5FF")
            paint.setShadowLayer(5f, 0f, 0f, Color.BLACK)
            val lines = node.label.split("\n")
            val inside = node.icon.isEmpty() && r > 24
            paint.textSize = if (inside) 17f else 12.5f
            val first = if (inside) node.y - (lines.size - 1) * 10f + 5 else node.y + r + 15
            lines.forEachIndexed { n, words ->
                val half = paint.measureText(words) / 2
                canvas.drawText(words, node.x.coerceIn(half + 3, DESIGN_WIDTH - half - 3), first + n * 19f, paint)
            }
            if (node.note.isNotEmpty()) {
                paint.textSize = 10f
                paint.color = argb(node.color)
                canvas.drawText(node.note, node.x, first + lines.size * 16f, paint)
            }
            paint.clearShadowLayer()
        }
        canvas.restore()
        postInvalidateDelayed(40)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val node = nodes.firstOrNull { hypot(event.x / k - it.x, event.y / k - it.y) <= it.radius + 14 }
        if (event.action == MotionEvent.ACTION_UP) node?.tap?.invoke()
        return node != null
    }
}

/** The five-step mission timeline drawn over the mission artwork. state: DONE, RUNNING, WAIT, FAILED or PENDING. */
class PipelineView(context: Context, private val steps: List<Triple<String, String, String>>) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w * 108 / DESIGN_WIDTH).toInt())
    }

    private fun color(state: String) = when (state) {
        "DONE" -> "#35D6A0"; "RUNNING" -> "#46D5FF"; "WAIT" -> "#FFA92E"; "FAILED" -> "#FF647C"; else -> "#5A7488"
    }

    override fun onDraw(canvas: Canvas) {
        val k = width / DESIGN_WIDTH
        val time = SystemClock.uptimeMillis() / 1000f
        canvas.scale(k, k)
        val gap = DESIGN_WIDTH / maxOf(steps.size, 1)
        steps.forEachIndexed { i, (name, state, note) ->
            val x = gap * i + gap / 2
            val y = 28f
            if (i < steps.lastIndex) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = argb(color(state))
                canvas.drawLine(x + 24, y, x + gap - 24, y, paint)
                path.reset()
                path.moveTo(x + gap - 30, y - 5); path.lineTo(x + gap - 23, y); path.lineTo(x + gap - 30, y + 5)
                canvas.drawPath(path, paint)
            }
            val r = 20f + if (state == "RUNNING" || state == "WAIT") 1.5f * sin(time * 4) else 0f
            paint.style = Paint.Style.FILL
            paint.color = argb("#0B1C2C")
            canvas.drawCircle(x, y, r, paint)
            paint.color = argb(color(state), 55)
            canvas.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.4f
            paint.color = argb(color(state))
            canvas.drawCircle(x, y, r, paint)
            if (state == "DONE") HudIcon.draw(canvas, paint, "check", x, y, 24f, argb(color(state)))
            else if (state != "PENDING") {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(x, y, 8f, paint)
            }
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            paint.textSize = 12.5f
            paint.color = argb("#EAF5FF")
            canvas.drawText(name, x, 68f, paint)
            paint.textSize = 10f
            paint.color = argb(color(state))
            canvas.drawText(if (state == "WAIT") "WAITING" else if (state == "DONE") "COMPLETED" else state, x, 82f, paint)
            paint.typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            paint.color = argb("#9CB4C8")
            canvas.drawText(note.take(18), x, 97f, paint)
        }
        postInvalidateDelayed(80)
    }
}

/** A voice line that moves with the microphone or the spoken reply. */
class WaveView(context: Context) : View(context) {

    var level = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f
        val step = height / 9f
        var x = 0f
        var i = 0
        paint.strokeWidth = step * 0.45f
        paint.color = argb("#46C8FF", 200)
        while (x < width) {
            val group = abs(sin(i * 0.11f)) * abs(sin(i * 0.53f + time * 3))
            val h = height * 0.04f + height * 0.46f * group * (0.35f + level.coerceAtMost(1f) * 0.65f)
            canvas.drawLine(x, height / 2f - h, x, height / 2f + h, paint)
            x += step
            i++
        }
        postInvalidateDelayed(60)
    }
}

/** Line icons in the style of the design images, drawn on a 24 by 24 grid. */
object HudIcon {

    private val path = Path()
    private val oval = RectF()

    fun draw(canvas: Canvas, paint: Paint, name: String, x: Float, y: Float, size: Float, color: Int) {
        val style = paint.style
        val width = paint.strokeWidth
        canvas.save()
        canvas.translate(x - size / 2, y - size / 2)
        canvas.scale(size / 24f, size / 24f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = color

        fun line(vararg p: Float) {
            path.reset()
            path.moveTo(p[0], p[1])
            var i = 2
            while (i < p.size) { path.lineTo(p[i], p[i + 1]); i += 2 }
            canvas.drawPath(path, paint)
        }
        fun circle(cx: Float, cy: Float, r: Float) = canvas.drawCircle(cx, cy, r, paint)
        fun rect(l: Float, t: Float, r: Float, b: Float, round: Float = 2f) {
            oval.set(l, t, r, b)
            canvas.drawRoundRect(oval, round, round, paint)
        }
        fun arc(l: Float, t: Float, r: Float, b: Float, from: Float, sweep: Float) {
            oval.set(l, t, r, b)
            canvas.drawArc(oval, from, sweep, false, paint)
        }

        when (name) {
            "menu" -> { line(3f, 6f, 21f, 6f); line(3f, 12f, 21f, 12f); line(3f, 18f, 21f, 18f) }
            "sliders" -> {
                line(4f, 6f, 20f, 6f); line(4f, 12f, 20f, 12f); line(4f, 18f, 20f, 18f)
                circle(9f, 6f, 2.2f); circle(15f, 12f, 2.2f); circle(8f, 18f, 2.2f)
            }
            "close" -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            "plus" -> { line(12f, 4f, 12f, 20f); line(4f, 12f, 20f, 12f) }
            "search" -> { circle(10.5f, 10.5f, 6.5f); line(15.5f, 15.5f, 21f, 21f) }
            "calendar" -> { rect(4f, 5f, 20f, 21f); line(4f, 10f, 20f, 10f); line(8f, 3f, 8f, 7f); line(16f, 3f, 16f, 7f) }
            "shield" -> line(12f, 3f, 20f, 6f, 19f, 14f, 12f, 21f, 5f, 14f, 4f, 6f, 12f, 3f)
            "code" -> { line(8f, 7f, 3f, 12f, 8f, 17f); line(16f, 7f, 21f, 12f, 16f, 17f) }
            "rocket" -> { line(5f, 14f, 10f, 9f, 15f, 4f, 20f, 4f, 20f, 9f, 15f, 14f, 10f, 19f); line(5f, 14f, 10f, 19f); circle(14.5f, 9.5f, 1.8f); line(6f, 18f, 3f, 21f) }
            "dollar" -> { line(12f, 3f, 12f, 21f); line(16f, 7f, 10f, 7f, 8f, 9.5f, 10f, 12f, 14f, 12f, 16f, 14.5f, 14f, 17f, 8f, 17f) }
            "mic" -> { rect(9f, 3f, 15f, 14f, 3f); arc(5.5f, 5f, 18.5f, 18f, 0f, 180f); line(12f, 18f, 12f, 21f) }
            "mute" -> { line(4f, 9f, 8f, 9f, 13f, 4f, 13f, 20f, 8f, 15f, 4f, 15f, 4f, 9f); line(16f, 9f, 21f, 15f); line(21f, 9f, 16f, 15f) }
            "speaker" -> { line(4f, 9f, 8f, 9f, 13f, 4f, 13f, 20f, 8f, 15f, 4f, 15f, 4f, 9f); arc(10f, 7f, 18f, 17f, -50f, 100f); arc(8f, 4f, 22f, 20f, -50f, 100f) }
            "send" -> line(3f, 4f, 21f, 12f, 3f, 20f, 6f, 12f, 3f, 4f)
            "up" -> { line(12f, 20f, 12f, 5f); line(6f, 11f, 12f, 5f, 18f, 11f) }
            "lock" -> { rect(5f, 11f, 19f, 21f); arc(8f, 3f, 16f, 13f, 180f, 180f) }
            "toggle" -> { rect(3f, 7f, 21f, 17f, 5f); circle(9f, 12f, 3f) }
            "chat" -> { rect(3f, 4f, 21f, 17f, 6f); line(8f, 17f, 6f, 21f, 12f, 17f); circle(8f, 10.5f, 0.6f); circle(12f, 10.5f, 0.6f); circle(16f, 10.5f, 0.6f) }
            "pin" -> { line(12f, 21f, 6f, 12f); line(12f, 21f, 18f, 12f); arc(5f, 3f, 19f, 16f, 150f, 240f); circle(12f, 9.5f, 2.4f) }
            "note" -> { line(14f, 4f, 4f, 4f, 4f, 20f, 20f, 20f, 20f, 11f); line(9f, 15f, 10f, 11f, 19f, 3f, 21f, 5f, 12f, 14f, 9f, 15f) }
            "swirl" -> { arc(3f, 3f, 21f, 21f, 0f, 250f); arc(7f, 7f, 18f, 18f, 90f, 270f); arc(10f, 10f, 14f, 14f, 180f, 270f) }
            "doc" -> { line(6f, 3f, 14f, 3f, 19f, 8f, 19f, 21f, 6f, 21f, 6f, 3f); line(9f, 12f, 16f, 12f); line(9f, 16f, 16f, 16f) }
            "brain" -> { arc(3f, 5f, 13f, 15f, 90f, 230f); arc(11f, 5f, 21f, 15f, -140f, 230f); arc(5f, 10f, 13f, 21f, 40f, 180f); arc(11f, 10f, 19f, 21f, -40f, 180f); line(12f, 6f, 12f, 20f) }
            "target" -> { circle(12f, 12f, 9f); circle(12f, 12f, 4.5f); line(12f, 12f, 21f, 3f) }
            "clock" -> { circle(12f, 13f, 8f); line(12f, 9f, 12f, 13f, 15f, 15f); line(4f, 6f, 7f, 3f); line(20f, 6f, 17f, 3f) }
            "trend" -> { line(3f, 17f, 9f, 11f, 13f, 14f, 21f, 6f); line(15f, 6f, 21f, 6f, 21f, 12f) }
            "bolt" -> line(13f, 2f, 5f, 14f, 11f, 14f, 10f, 22f, 19f, 9f, 13f, 9f, 13f, 2f)
            "people" -> { circle(9f, 8f, 3.5f); arc(2f, 13f, 16f, 27f, 180f, 180f); circle(17f, 9f, 2.5f); arc(14f, 13f, 22f, 23f, -90f, 90f) }
            "person" -> { circle(12f, 8f, 4f); arc(4f, 13f, 20f, 29f, 180f, 180f) }
            "nodes" -> { circle(5f, 6f, 2.5f); circle(19f, 7f, 2.5f); circle(12f, 13f, 2.5f); circle(7f, 20f, 2.5f); circle(18f, 19f, 2.5f); line(7f, 7f, 10f, 12f); line(17f, 8f, 14f, 12f); line(11f, 15f, 8f, 18f); line(14f, 15f, 17f, 17f) }
            "spark" -> line(10f, 3f, 12f, 10f, 19f, 12f, 12f, 14f, 10f, 21f, 8f, 14f, 1f, 12f, 8f, 10f, 10f, 3f)
            "check" -> line(5f, 13f, 10f, 17f, 19f, 7f)
            "checkring" -> { circle(12f, 12f, 9f); line(8f, 12f, 11f, 15f, 16f, 9f) }
            "warn" -> { line(12f, 3f, 22f, 20f, 2f, 20f, 12f, 3f); line(12f, 9f, 12f, 14f); circle(12f, 17f, 0.6f) }
            "globe" -> { circle(12f, 12f, 9f); line(3f, 12f, 21f, 12f); arc(8f, 3f, 16f, 21f, 0f, 360f) }
            "chart" -> { line(4f, 20f, 4f, 14f); line(9f, 20f, 9f, 10f); line(14f, 20f, 14f, 13f); line(19f, 20f, 19f, 6f); line(5f, 8f, 9f, 5f, 14f, 8f, 20f, 3f) }
            "wave" -> { line(3f, 10f, 3f, 14f); line(7f, 7f, 7f, 17f); line(12f, 3f, 12f, 21f); line(17f, 7f, 17f, 17f); line(21f, 10f, 21f, 14f) }
            "voiceid" -> { arc(5f, 5f, 19f, 19f, 0f, 360f); arc(8f, 8f, 16f, 16f, 30f, 300f); line(3f, 7f, 3f, 3f, 7f, 3f); line(17f, 3f, 21f, 3f, 21f, 7f); line(21f, 17f, 21f, 21f, 17f, 21f); line(7f, 21f, 3f, 21f, 3f, 17f) }
            "text" -> { line(3f, 5f, 13f, 5f); line(8f, 5f, 8f, 19f); line(14f, 12f, 21f, 12f); line(14f, 16f, 21f, 16f); line(14f, 20f, 21f, 20f) }
            "link" -> { arc(3f, 9f, 13f, 19f, 40f, 260f); arc(11f, 5f, 21f, 15f, -140f, 260f); line(9f, 15f, 15f, 9f) }
            "swap" -> { line(4f, 8f, 20f, 8f, 16f, 4f); line(20f, 16f, 4f, 16f, 8f, 20f) }
        }
        canvas.restore()
        paint.style = style
        paint.strokeWidth = width
    }
}

/** A single icon as a view, optionally inside a round or square button. */
class IconView(
    context: Context,
    private val name: String,
    private val color: String = "#EAF5FF",
    private val iconSize: Float = 0.6f,
    private val fill: String? = null,
    private val border: String? = null,
    private val round: Float = 0.5f,
    private val glow: Boolean = false
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height).toFloat()
        val inset = if (glow) side * 0.12f else 1f
        box.set(inset, inset, width - inset, height - inset)
        val radius = (side - inset * 2) * round
        paint.style = Paint.Style.FILL
        if (glow) {
            paint.shader = RadialGradient(width / 2f, height / 2f, side / 2, argb(color, 170), 0, Shader.TileMode.CLAMP)
            canvas.drawCircle(width / 2f, height / 2f, side / 2, paint)
            paint.shader = null
        }
        fill?.let { paint.color = argb(it); canvas.drawRoundRect(box, radius, radius, paint) }
        border?.let {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = side * 0.035f
            paint.color = argb(it)
            canvas.drawRoundRect(box, radius, radius, paint)
        }
        HudIcon.draw(canvas, paint, name, width / 2f, height / 2f, side * iconSize, argb(color))
    }
}
