package com.jarvis.wakeword

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

private const val LINE = 0xFF252B38.toInt()
private const val ACCENT = 0xFF4FD8FF.toInt()

/** The spinning core: one arc for each agent, coloured as that agent is checked. */
class SpinView(context: Context) : View(context) {

    var segments = IntArray(Agents.all.size) { LINE }
    var fast = true
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val time = SystemClock.uptimeMillis() / 1000f
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f * 0.82f
        val speed = if (fast) 140f else 14f

        paint.style = Paint.Style.FILL
        val pulse = 0.5f + 0.06f * sin(time * if (fast) 6f else 2f)
        paint.shader = RadialGradient(cx, cy, r * pulse, intArrayOf(Color.WHITE, ACCENT, 0), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * pulse, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = r * 0.07f
        box.set(cx - r, cy - r, cx + r, cy + r)
        val step = 360f / segments.size
        segments.forEachIndexed { i, color ->
            paint.color = color
            canvas.drawArc(box, time * speed + i * step, step * 0.62f, false, paint)
        }
        paint.strokeWidth = r * 0.025f
        paint.color = ACCENT
        box.inset(r * 0.2f, r * 0.2f)
        canvas.drawArc(box, -time * speed * 1.4f, 120f, false, paint)
        canvas.drawArc(box, -time * speed * 1.4f + 180, 60f, false, paint)
        postInvalidateDelayed(if (fast) 16 else 50)
    }
}
