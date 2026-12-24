package com.jarvis.wakeword

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Phase 5: see, search, change and delete what JARVIS remembers.
 * It works on a plain list of lines, so it fits any way the memories are stored.
 */
object MemoryScreen {

    fun show(activity: Activity, load: () -> List<String>, save: (List<String>) -> Unit) {
        val items = load().toMutableList()
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

        val search = EditText(activity).apply {
            hint = "Search memories"
            isSingleLine = true
        }
        val count = TextView(activity)
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        lateinit var fill: () -> Unit

        fun edit(index: Int) {
            val box = EditText(activity).apply {
                setText(if (index >= 0) items[index] else "")
                hint = "For example: I prefer short answers"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setSelection(text.length)
            }
            val holder = LinearLayout(activity).apply {
                setPadding(dp(18), dp(8), dp(18), 0)
                addView(box, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val dialog = AlertDialog.Builder(activity)
                .setTitle(if (index >= 0) "Edit memory" else "New memory")
                .setView(holder)
                .setPositiveButton("Save") { _, _ ->
                    val text = box.text.toString().trim().replace(Regex("\\s*\\n\\s*"), " ")
                    if (text.isNotEmpty()) {
                        if (index >= 0) items[index] = text else items.add(0, text)
                        save(items.toList())
                        fill()
                    }
                }
                .setNegativeButton("Cancel", null)
            if (index >= 0) dialog.setNeutralButton("Delete") { _, _ ->
                AlertDialog.Builder(activity)
                    .setMessage("Forget this?\n\n${items[index]}")
                    .setPositiveButton("Forget") { _, _ ->
                        items.removeAt(index)
                        save(items.toList())
                        fill()
                    }
                    .setNegativeButton("Keep", null)
                    .show()
            }
            dialog.show()
        }

        fill = {
            rows.removeAllViews()
            val words = search.text.toString().trim()
            var shown = 0
            items.forEachIndexed { index, item ->
                if (words.isNotEmpty() && !item.contains(words, ignoreCase = true)) return@forEachIndexed
                shown++
                rows.addView(TextView(activity).apply {
                    text = item
                    textSize = 15f
                    setPadding(0, dp(12), 0, dp(12))
                    isClickable = true
                    setOnClickListener { edit(index) }
                })
            }
            count.text = when {
                items.isEmpty() -> "Nothing saved yet. Tap Add to teach JARVIS something."
                words.isEmpty() -> "${items.size} memories. Tap one to change or delete it."
                else -> "$shown of ${items.size} match."
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(text: Editable?) = fill()
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(search)
            addView(count)
            addView(ScrollView(activity).apply { addView(rows) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(Button(activity).apply {
                text = "Add a memory"
                setOnClickListener { edit(-1) }
            })
        }
        fill()
        AlertDialog.Builder(activity)
            .setTitle("Memory")
            .setView(box)
            .setPositiveButton("Close", null)
            .show()
    }
}
