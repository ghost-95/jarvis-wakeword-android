package com.jarvis.wakeword

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Shared JARVIS futuristic interface components.
 * Native Android Views only. No additional dependencies.
 */
object HudDesign {

    const val CYAN = "#50DFFF"
    const val BLUE = "#469DFF"
    const val PURPLE = "#B58AFF"
    const val AMBER = "#FFBD58"
    const val GREEN = "#49E6AE"
    const val RED = "#FF647C"
    const val WHITE = "#EAF5FF"
    const val MUTED = "#91A9BE"
    const val BACKGROUND = "#060D18"
    const val SURFACE = "#101D2C"

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun color(value: String): Int = Color.parseColor(value)

    fun panel(
        context: Context,
        fill: String = SURFACE,
        border: String = "#354C65",
        radius: Int = 16
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color(fill))
        cornerRadius = dp(context, radius).toFloat()
        setStroke(dp(context, 1), color(border))
    }

    fun text(
        context: Context,
        value: String,
        size: Float = 14f,
        tint: String = WHITE,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(tint))
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(dp(context, 3).toFloat(), 1f)
    }

    fun page(context: Context): LinearLayout {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(context, 16),
                dp(context, 16),
                dp(context, 16),
                dp(context, 28)
            )
            clipChildren = false
            clipToPadding = false
        }

        return content
    }

    fun scrollPage(context: Context, content: View): ScrollView =
        ScrollView(context).apply {
            setBackgroundColor(color(BACKGROUND))
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }

    fun heading(
        context: Context,
        title: String,
        subtitle: String = ""
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(context, 8), 0, dp(context, 18))

        addView(text(context, "J.A.R.V.I.S.  /  COMMAND SYSTEM", 9f, CYAN, true).apply {
            letterSpacing = 0.14f
        })

        addView(text(context, title, 24f, WHITE, true).apply {
            setPadding(0, dp(context, 8), 0, dp(context, 4))
        })

        if (subtitle.isNotBlank()) {
            addView(text(context, subtitle, 11f, MUTED))
        }

        addView(View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    color(CYAN),
                    color("#235B85"),
                    Color.TRANSPARENT
                )
            )
        }, LinearLayout.LayoutParams(-1, dp(context, 1)).apply {
            topMargin = dp(context, 14)
        })
    }

    fun section(
        context: Context,
        title: String
    ): TextView = text(context, title.uppercase(), 10f, CYAN, true).apply {
        letterSpacing = 0.13f
        setPadding(0, dp(context, 17), 0, dp(context, 9))
    }

    fun card(
        context: Context,
        title: String,
        value: String,
        description: String = "",
        accent: String = CYAN
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = panel(context, "#101E2E", accent, 16)
        setPadding(
            dp(context, 14),
            dp(context, 13),
            dp(context, 14),
            dp(context, 13)
        )

        addView(text(context, title.uppercase(), 9f, MUTED, true))

        addView(text(context, value, 22f, accent, true).apply {
            setPadding(0, dp(context, 7), 0, dp(context, 4))
        })

        if (description.isNotBlank()) {
            addView(text(context, description, 10f, MUTED))
        }
    }

    fun status(
        context: Context,
        label: String,
        active: Boolean = true,
        accent: String = GREEN
    ): TextView = text(
        context,
        (if (active) "●  " else "○  ") + label.uppercase(),
        10f,
        if (active) accent else MUTED,
        true
    ).apply {
        background = panel(
            context,
            "#10202C",
            if (active) accent else "#344353",
            20
        )
        gravity = Gravity.CENTER
        setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
    }

    fun action(
        context: Context,
        title: String,
        accent: String = CYAN,
        onClick: () -> Unit
    ): TextView = text(context, title, 12f, WHITE, true).apply {
        gravity = Gravity.CENTER
        background = panel(context, "#132438", accent, 12)
        setPadding(dp(context, 13), dp(context, 12), dp(context, 13), dp(context, 12))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun row(context: Context, vararg children: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            children.forEachIndexed { index, child ->
                addView(child, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index > 0) marginStart = dp(context, 7)
                    marginEnd = dp(context, 3)
                })
            }
        }

    fun spacer(context: Context, height: Int = 10): View =
        View(context).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(context, height))
        }
}
