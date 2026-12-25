package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Saved relationships between companies, people and filings, built from what you look up. */
object Graph {

    class Link(val from: String, val fromType: String, val how: String, val to: String, val toType: String)

    private fun file(context: Context) = File(context.filesDir, "graph.json")

    @Synchronized
    fun links(context: Context): List<Link> = runCatching {
        val array = JSONArray(file(context).readText())
        List(array.length()) {
            val row = array.getJSONArray(it)
            Link(row.getString(0), row.getString(1), row.getString(2), row.getString(3), row.getString(4))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, new: List<Link>) {
        if (new.isEmpty()) return
        val all = (links(context) + new).distinctBy { listOf(it.from, it.how, it.to) }.takeLast(600)
        val array = JSONArray()
        all.forEach { array.put(JSONArray(listOf(it.from, it.fromType, it.how, it.to, it.toType))) }
        file(context).writeText(array.toString())
    }
}

/** Drag to move, tap a dot for its relationships, type to search. */
class GraphActivity : Activity() {

    private inner class Map(context: Context) : View(context) {
        var search = ""
            set(value) { field = value; invalidate() }
        private val links = Graph.links(context)
        private val types = links.flatMap { listOf(it.from to it.fromType, it.to to it.toType) }.toMap()
        private val spots = HashMap<String, Pair<Float, Float>>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = resources.displayMetrics.density
        private var dx = 0f
        private var dy = 0f

        private val touch = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onScroll(a: MotionEvent?, b: MotionEvent, x: Float, y: Float): Boolean {
                dx -= x
                dy -= y
                invalidate()
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val near = spots.minByOrNull { hypot(it.value.first + dx - e.x, it.value.second + dy - e.y) } ?: return true
                if (hypot(near.value.first + dx - e.x, near.value.second + dy - e.y) < 30 * d) details(near.key)
                return true
            }
        })

        override fun onTouchEvent(event: MotionEvent) = touch.onTouchEvent(event)

        private fun details(name: String) {
            val lines = links.filter { it.from == name || it.to == name }
                .joinToString("\n\n") { "${it.from} → ${it.how} → ${it.to}" }
            AlertDialog.Builder(context).setTitle(name).setMessage(lines).setPositiveButton("Close", null).show()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            spots.clear()
            // Companies spread from the middle; their neighbours circle them
            types.filter { it.value == "company" }.keys.forEachIndexed { i, name ->
                val angle = i * 2.4f
                val far = sqrt(i.toFloat()) * 170 * d
                spots[name] = (w / 2f + cos(angle) * far) to (h / 2f + sin(angle) * far)
            }
            val count = HashMap<String, Int>()
            links.forEach { link ->
                val hub = if (link.fromType == "company") link.from else link.to
                val leaf = if (hub == link.from) link.to else link.from
                if (leaf in spots) return@forEach
                val centre = spots[hub] ?: ((w / 2f) to (h / 2f))
                val n = count.merge(hub, 1, Int::plus)!!
                val far = (80 + 20 * (n / 8)) * d
                spots[leaf] = (centre.first + cos(n * 0.8f) * far) to (centre.second + sin(n * 0.8f) * far)
            }
        }

        override fun onDraw(canvas: Canvas) {
            paint.textSize = 10 * d
            paint.textAlign = Paint.Align.CENTER
            if (links.isEmpty()) {
                paint.color = Color.GRAY
                canvas.drawText("Empty. Try: insider trades NVDA", width / 2f, height / 2f, paint)
                return
            }
            canvas.translate(dx, dy)
            paint.strokeWidth = d
            paint.color = Color.argb(80, 100, 180, 255)
            links.forEach {
                val a = spots[it.from] ?: return@forEach
                val b = spots[it.to] ?: return@forEach
                canvas.drawLine(a.first, a.second, b.first, b.second, paint)
            }
            spots.forEach { (name, spot) ->
                val hit = search.isEmpty() || name.contains(search, true)
                paint.color = when (types[name]) {
                    "company" -> Color.rgb(70, 200, 255)
                    "person" -> Color.rgb(255, 190, 70)
                    else -> Color.rgb(176, 124, 255)
                }
                paint.alpha = if (hit) 255 else 50
                canvas.drawCircle(spot.first, spot.second, (if (types[name] == "company") 12 else 7) * d, paint)
                paint.color = Color.WHITE
                paint.alpha = if (hit) 230 else 50
                canvas.drawText(name.take(22), spot.first, spot.second + 22 * d, paint)
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val map = Map(this)
        val box = EditText(this).apply {
            hint = "Search companies or people"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { map.search = s.toString() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(3, 7, 16))
            setPadding(0, (32 * resources.displayMetrics.density).toInt(), 0, 0)
            addView(box)
            addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }
}
