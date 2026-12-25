package com.jarvis.wakeword

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object HudTheme {
    const val BG_VOID = 0xFF030710.toInt()
    const val BG_PANEL = 0xFF0A1422.toInt()
    const val BG_CHIP = 0xFF0D1B29.toInt()
    const val BORDER_CYAN = 0xFF2D6EA0.toInt()
    const val BORDER_GOLD = 0xFF8A6828.toInt()
    const val TEXT_PRIMARY = 0xFFE8F3FA.toInt()
    const val TEXT_MUTED = 0xFF96BED7.toInt()
    const val ACCENT_CYAN = 0xFF5AC8FF.toInt()
    const val ACCENT_GOLD = 0xFFFFBE46.toInt()

    fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    fun panel(context: Context, border: Int = BORDER_CYAN, radiusDp: Int = 14): GradientDrawable =
        GradientDrawable().apply {
            setColor(BG_PANEL)
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(dp(context, 1), border)
        }

    fun label(context: Context, text: String, sizeSp: Float, color: Int = TEXT_PRIMARY): TextView =
        TextView(context).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            setPadding(0, dp(context, 3), 0, dp(context, 3))
        }

    fun pillButton(context: Context, text: String, accent: Int = BORDER_CYAN, onClick: () -> Unit): Button =
        Button(context).apply {
            this.text = text
            textSize = 11f
            setTextColor(TEXT_PRIMARY)
            background = GradientDrawable().apply {
                setColor(BG_CHIP)
                cornerRadius = dp(context, 12).toFloat()
                setStroke(dp(context, 1), accent)
            }
            setOnClickListener { onClick() }
        }

    fun kpiCard(context: Context, title: String, value: String, subtitle: String, accent: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = panel(context, accent, 12)
            setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
            addView(label(context, title, 10f, TEXT_MUTED))
            addView(label(context, value, 16f, accent))
            addView(label(context, subtitle, 10f, TEXT_MUTED))
        }

    fun row(context: Context, vararg views: View): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { v ->
            addView(
                v,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    val m = dp(context, 3)
                    setMargins(m, m, m, m)
                }
            )
        }
    }

    fun statusColor(active: Boolean): Int = if (active) ACCENT_CYAN else Color.argb(180, 140, 180, 205)
}
