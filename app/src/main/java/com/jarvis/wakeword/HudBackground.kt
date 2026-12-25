package com.jarvis.wakeword

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** Deep gradient with a faint grid of crosses and two hairlines. */
class HudBackground(private val density: Float) : Drawable() {

    companion object {
        /** Theme colour of the grid and hairline. */
        var accent = 0x55C8E6
    }

    private val fill = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = density }

    override fun onBoundsChange(bounds: Rect) {
        fill.shader = LinearGradient(
            0f, 0f, 0f, bounds.height().toFloat(),
            intArrayOf(0xFF0A1422.toInt(), 0xFF04080F.toInt(), 0xFF020409.toInt()),
            null, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, fill)
        val step = 56 * density
        val arm = 3 * density
        line.color = (0x22 shl 24) or accent
        var y = step / 2
        while (y < bounds.height()) {
            var x = step / 2
            while (x < bounds.width()) {
                canvas.drawLine(x - arm, y, x + arm, y, line)
                canvas.drawLine(x, y - arm, x, y + arm, line)
                x += step
            }
            y += step
        }
        line.color = (0x33 shl 24) or accent
        val edge = 8 * density
        canvas.drawLine(edge, bounds.height() * 0.09f, bounds.width() - edge, bounds.height() * 0.09f, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
