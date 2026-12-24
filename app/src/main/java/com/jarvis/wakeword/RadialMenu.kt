package com.jarvis.wakeword

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.sin

/** Agents arranged in a ring around the orb. */
class RadialMenu(context: Context, private val onPick: (String) -> Unit) :
    Dialog(context, android.R.style.Theme_Material_NoActionBar) {

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val metrics = context.resources.displayMetrics
        fun dp(v: Int) = (v * metrics.density).toInt()
        val side = minOf(metrics.widthPixels, metrics.heightPixels)
        val item = dp(62)
        val radius = (side - item) / 2f - dp(6)

        val ring = FrameLayout(context)
        val orb = OrbView(context)
        ring.addView(orb, FrameLayout.LayoutParams(side / 2, side / 2, Gravity.CENTER))
        orb.setOnClickListener { dismiss() }

        Agents.all.forEachIndexed { index, agent ->
            val angle = 2 * Math.PI * index / Agents.all.size - Math.PI / 2
            val chip = TextView(context).apply {
                text = agent.name
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(13, 27, 41))
                    setStroke(dp(2), agent.color)
                }
                setOnClickListener {
                    dismiss()
                    onPick(agent.name)
                }
            }
            ring.addView(chip, FrameLayout.LayoutParams(item, item, Gravity.CENTER))
            chip.translationX = (radius * cos(angle)).toFloat()
            chip.translationY = (radius * sin(angle)).toFloat()
        }

        val root = FrameLayout(context).apply { background = HudBackground(metrics.density) }
        root.addView(ring, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        setContentView(root)
    }
}
