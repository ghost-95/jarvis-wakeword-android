package com.jarvis.wakeword

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HomePanel {

    private const val BG = "#07111D"
    private const val PANEL = "#101E2D"
    private const val CYAN = "#48DFFF"
    private const val MUTED = "#91A9BE"
    private const val WHITE = "#EAF6FF"
    private const val BLUE = "#439DFF"
    private const val PURPLE = "#B78AFF"
    private const val AMBER = "#FFBD58"
    private const val GREEN = "#43E6B0"

    val themes = mapOf(
        "blue" to 0x55C8E6,
        "gold" to 0xF2C14E,
        "red" to 0xFF5A5F,
        "green" to 0x5AE6A0,
        "purple" to 0xB07CFF
    )

    fun accent(context: Context) =
        themes[Brain.prefs(context).getString("theme", "blue")]
            ?: themes.getValue("blue")

    fun build(context: Context, run: (String) -> Unit): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        fun color(value: String) = Color.parseColor(value)

        fun background(
            fill: String = PANEL,
            stroke: String = "#354D63",
            radius: Int = 18
        ) = GradientDrawable().apply {
            setColor(color(fill))
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), color(stroke))
        }

        fun label(
            value: String,
            size: Float = 13f,
            tint: String = WHITE,
            bold: Boolean = false
        ) = TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color(tint))
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(16))
            clipChildren = false
            clipToPadding = false
        }

        fun sectionTitle(value: String) {
            root.addView(label(value, 11f, CYAN, true).apply {
                letterSpacing = 0.16f
                setPadding(dp(5), dp(17), dp(5), dp(8))
            })
        }

        fun card(
            title: String,
            value: String,
            detail: String,
            accent: String,
            action: (() -> Unit)? = null
        ) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = background(
                "#111F2E",
                accent,
                16
            )
            setPadding(dp(13), dp(12), dp(10), dp(12))
            addView(label(title.uppercase(), 9f, MUTED, true))
            addView(label(value, 23f, accent, true).apply {
                setPadding(0, dp(5), 0, dp(3))
            })
            addView(label(detail, 10f, MUTED))
            if (action != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        }

        fun cardRow(first: View, second: View) {
            root.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(first, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = dp(5)
                })
                addView(second, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(5)
                })
            }, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(10)
            })
        }

        fun action(
            icon: String,
            title: String,
            detail: String,
            accent: String,
            click: () -> Unit
        ) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = background("#111F2E", "#30465C", 14)
            setPadding(dp(10), dp(12), dp(8), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }

            addView(TextView(context).apply {
                text = icon
                textSize = 21f
                gravity = Gravity.CENTER
                setTextColor(color(accent))
            }, LinearLayout.LayoutParams(dp(35), dp(38)))

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), 0, 0, 0)
                addView(label(title, 12f, WHITE, true))
                addView(label(detail, 9f, MUTED).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

        // Read actual device and application information.
        val prefs = Brain.prefs(context)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val ledger = runCatching {
            JSONArray(prefs.getString("ledger", "[]"))
        }.getOrDefault(JSONArray())

        var sales = 0.0
        for (i in 0 until ledger.length()) {
            runCatching {
                val entry = ledger.getJSONObject(i)
                if (entry.optString("kind") == "sale" &&
                    entry.optString("day") == today
                ) {
                    sales += entry.optDouble("amount", 0.0)
                }
            }
        }

        val tasks = runCatching { Extras.tasks(context).size }.getOrDefault(0)
        val reminders = runCatching {
            JSONArray(prefs.getString("reminders", "[]")).length()
        }.getOrDefault(0)

        val battery = runCatching {
            context.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                .coerceIn(0, 100)
        }.getOrDefault(0)

        // Dashboard heading.
        root.addView(label("AUTONOMOUS ORCHESTRATION SYSTEM", 9f, CYAN, true).apply {
            letterSpacing = 0.17f
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(5))
        })

        root.addView(label("Hello Sir.", 25f, WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(2))
        })

        root.addView(label(
            "All systems ready. Awaiting your next directive.",
            11f, MUTED
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })

        // Animated orbital agent visualization.
        val orbital = OrbitalHudCanvas(context).apply {
            accentColor = color(CYAN)
            nodes = listOf(
                "RESEARCH", "PLAN", "CODE",
                "FINANCE", "SECURITY", "EXEC"
            )
            contentDescription = "Animated JARVIS agent network"
        }

        root.addView(orbital, LinearLayout.LayoutParams(-1, dp(245)).apply {
            bottomMargin = dp(8)
        })

        // Real system status.
        val status = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = background("#102C36", "#287B83", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addView(label("●", 12f, GREEN, true))
            addView(label("  JARVIS CORE", 11f, GREEN, true))
            addView(label("  •  DEVICE ONLINE", 10f, MUTED))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        sectionTitle("LIVE SYSTEM OVERVIEW")

        cardRow(
            card("Active tasks", tasks.toString(), "Application task list", CYAN) {
                run("show tasks")
            },
            card("Reminders", reminders.toString(), "Saved reminders", BLUE) {
                run("show my reminders")
            }
        )

        cardRow(
            card("Sales today", "₹%.0f".format(sales), "Recorded sales ledger", AMBER) {
                run("business summary")
            },
            card("Battery", "$battery%", "Current device battery", GREEN) {
                run("phone report")
            }
        )

        // Existing feature screens and their real entry points.
        sectionTitle("COMMAND CENTRE")

        cardRow(
            action("◎", "The Vortex", "Multi-agent orchestration", CYAN) {
                context.startActivity(Intent(context, VortexActivity::class.java))
            },
            action("◈", "Mission Hub", "Mission execution", GREEN) {
                context.startActivity(Intent(context, MissionsActivity::class.java))
            }
        )

        cardRow(
            action("⌘", "Financial Intel", "Financial intelligence", AMBER) {
                context.startActivity(Intent(context, FinanceActivity::class.java))
            },
            action("⌬", "Knowledge Graph", "Entity relationships", PURPLE) {
                context.startActivity(Intent(context, GraphActivity::class.java))
            }
        )

        sectionTitle("INTELLIGENCE & TOOLS")

        cardRow(
            action("◉", "Memory Bank", "Recall saved information", PURPLE) {
                run("show my saved memories")
            },
            action("⌕", "Universal Search", "Search and verify information", BLUE) {
                run("Open universal search")
            }
        )

        cardRow(
            action("</>", "Coding Agent", "Software development", GREEN) {
                run("Open coding agent")
            },
            action("⚙", "System Settings", "Configure JARVIS", CYAN) {
                run("Open JARVIS settings")
            }
        )

        sectionTitle("QUICK DIRECTIVES")

        val quick = listOf(
            Triple("Brief Me", "Daily briefing", "brief me"),
            Triple("Locate", "Device location", "locate me"),
            Triple("Notes", "Personal notes", "show notes"),
            Triple("Phone Status", "Device diagnostics", "phone report")
        )

        quick.chunked(2).forEach { pair ->
            cardRow(
                action("✦", pair[0].first, pair[0].second, CYAN) {
                    run(pair[0].third)
                },
                action("✦", pair[1].first, pair[1].second, BLUE) {
                    run(pair[1].third)
                }
            )
        }

        // Smooth entrance without continuous animation or heavy rendering.
        for (i in 0 until root.childCount) {
            root.getChildAt(i).apply {
                alpha = 0f
                translationY = dp(10).toFloat()
                animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((i * 25L).coerceAtMost(300L))
                    .setDuration(260)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }

        return root
    }
}
