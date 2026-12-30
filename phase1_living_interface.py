#!/usr/bin/env python3
"""Apply Phase 1: JARVIS Living Interface bottom navigation.

Run from the repository root:
    python phase1_living_interface.py
"""
from pathlib import Path
from datetime import datetime
import sys

TARGET = Path("app/src/main/java/com/jarvis/wakeword/HudActivity.kt")
if not TARGET.exists():
    sys.exit(f"ERROR: {TARGET} not found. Run this script from the repository root.")

source = TARGET.read_text(encoding="utf-8")
original = source

old_groups = '''        private val GROUPS = linkedMapOf(
            "HOME" to listOf("HOME"),
            "CHAT" to listOf("CHAT", "VOICE", "SEARCH"),
            "TASKS" to listOf("MISSIONS", "VORTEX", "FINANCE", "GRAPH", "CODE LAB"),
            "SPORTS" to listOf("SPORTS"),
            "SETTINGS" to listOf("SETTINGS", "SECURITY", "MEMORY", "SKILLS"))'''
new_groups = '''        /** Five phone-first destinations. Secondary tools remain in the Agents hub and drawer. */
        private val GROUPS = linkedMapOf(
            "HOME" to listOf("HOME"),
            "AGENTS" to listOf("AGENTS", "SEARCH", "MISSIONS", "VORTEX", "SECURITY", "GRAPH", "MEMORY", "SKILLS", "CODE LAB", "SPORTS"),
            "COMMUNICATION" to listOf("CHAT", "VOICE"),
            "FINANCIAL" to listOf("FINANCE"),
            "SETTINGS" to listOf("SETTINGS"))'''
if source.count(old_groups) != 1:
    sys.exit("ERROR: Navigation group block did not match exactly once. No files changed.")
source = source.replace(old_groups, new_groups)

old_names = '''        private val NAMES = mapOf("VOICE" to "VOICE", "CHAT" to "CHAT", "VORTEX" to "AUTOPILOT", "MISSIONS" to "MISSIONS", "FINANCE" to "FINANCE",
            "GRAPH" to "GRAPH", "SECURITY" to "SECURITY")'''
new_names = '''        private val NAMES = mapOf(
            "AGENTS" to "AGENTS", "VOICE" to "VOICE", "CHAT" to "CHAT",
            "VORTEX" to "AUTOPILOT", "MISSIONS" to "MISSIONS", "FINANCE" to "FINANCE",
            "GRAPH" to "KNOWLEDGE GRAPH", "SECURITY" to "SECURITY")'''
if source.count(old_names) != 1:
    sys.exit("ERROR: Screen-name block did not match exactly once. No files changed.")
source = source.replace(old_names, new_names)

old_render = '''            "HOME" -> home(missions)
            "SPORTS" -> sportsScreen()'''
new_render = '''            "HOME" -> home(missions)
            "AGENTS" -> agentsScreen()
            "SPORTS" -> sportsScreen()'''
if source.count(old_render) != 1:
    sys.exit("ERROR: Render screen switch did not match exactly once. No files changed.")
source = source.replace(old_render, new_render)

old_layout = '''            addView(header)
            addView(View(context).apply { setBackgroundColor(argb("#1C3346")) }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(tabs)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))'''
new_layout = '''            addView(header)
            addView(View(context).apply { setBackgroundColor(argb("#1C3346")) }, LinearLayout.LayoutParams(-1, maxOf(1, u(1))))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))'''
if source.count(old_layout) != 1:
    sys.exit("ERROR: Main screen layout block did not match exactly once. No files changed.")
source = source.replace(old_layout, new_layout)

old_bottom = '''            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(18), u(6), u(18), u(8)) })
        }'''
new_bottom = '''            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u(12), u(6), u(12), u(5)) })
            // Primary navigation stays at the bottom, where it is reachable by thumb.
            addView(tabs, LinearLayout.LayoutParams(-1, -2))
        }'''
if source.count(old_bottom) != 1:
    sys.exit("ERROR: Bottom composer block did not match exactly once. No files changed.")
source = source.replace(old_bottom, new_bottom)

start_marker = "    private fun drawTabs(missions: List<JSONObject>) {"
end_marker = "    private fun corner() {"
if source.count(start_marker) != 1 or source.count(end_marker) != 1:
    sys.exit("ERROR: Navigation function boundaries were not found uniquely. No files changed.")
start = source.index(start_marker)
end = source.index(end_marker, start)
new_draw_tabs = '''    private fun drawTabs(missions: List<JSONObject>) {
        tabs.removeAllViews()
        tabs.orientation = LinearLayout.HORIZONTAL
        tabs.gravity = Gravity.CENTER
        tabs.setPadding(u(5), u(7), u(5), u(7))
        tabs.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(argb("#151D32"), argb("#0B1423"))
        ).apply {
            cornerRadii = floatArrayOf(u(17).toFloat(), u(17).toFloat(), u(17).toFloat(), u(17).toFloat(),
                0f, 0f, 0f, 0f)
            setStroke(maxOf(1, u(1)), argb("#344B70"))
        }

        val destinations = listOf(
            Triple("HOME", "⌂", "HOME"),
            Triple("AGENTS", "✧", "AGENTS"),
            Triple("COMMUNICATION", "◉", "TALK"),
            Triple("FINANCIAL", "⌁", "FINANCE"),
            Triple("SETTINGS", "⚙", "SYSTEM")
        )
        val selectedGroup = GROUPS.entries.firstOrNull { tab in it.value }?.key ?: "HOME"

        destinations.forEach { (destination, glyph, label) ->
            val selected = destination == selectedGroup
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(u(2), u(4), u(2), u(3))
                isClickable = true
                isFocusable = true
                background = if (selected) shape("#202B49", "#6C78C8", 12, 1.2f)
                    else shape("#00000000", "#00000000", 12, 0f)
                addView(text(glyph, 21f, if (selected) "#A8E9FF" else "#8295B5", selected).apply {
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, u(25)))
                addView(text(label, 9f, if (selected) "#D9F6FF" else "#8FA2BC", selected).apply {
                    gravity = Gravity.CENTER
                    setSingleLine(true)
                }, LinearLayout.LayoutParams(-1, u(15)))
                contentDescription = label
                setOnClickListener {
                    val destinationPages = GROUPS[destination] ?: return@setOnClickListener
                    open(destinationPages.first())
                }
            }
            tabs.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = u(2)
                marginEnd = u(2)
            })
        }
    }

'''
source = source[:start] + new_draw_tabs + source[end:]

home_marker = "    private fun home(missions: List<JSONObject>) {"
if source.count(home_marker) != 1:
    sys.exit("ERROR: Home screen insertion point was not found uniquely. No files changed.")
agents_method = '''    /*** Specialist directory. Each card opens the existing working feature screen. */
    private fun agentsScreen() {
        subtitle.text = "THE NETWORK • SPECIALIST SYSTEMS"
        add(card("THE NETWORK", "Seven focused systems. JARVIS coordinates them and routes work to the right specialist.",
            "spark", "#B7A7FF", "#15172B", "#514A85"), 5)
        add(row(
            card("FRIDAY", "Voice, speech and hands-free communication", "chat", "#8FE9FF") { open("VOICE") },
            card("XAVIER", "Research, universal search and verification", "search", "#B9A7FF") { open("SEARCH") }
        ), 9)
        add(row(
            card("ROCKET", "Coding, engineering and app development", "code", "#83DCCB") { open("CODE LAB") },
            card("ULTRON", "Security, permissions and system monitoring", "shield", "#F0A0B7") { open("SECURITY") }
        ), 9)
        add(row(
            card("FURY", "Missions, planning and automation", "target", "#F1C77C") { open("MISSIONS") },
            card("VISION", "Knowledge, memory and relationships", "brain", "#A9B8FF") { open("MEMORY") }
        ), 9)
        add(card("STRANGE", "Financial intelligence, markets and watchlists",
            "trend", "#D6B5FF") { open("FINANCE") }, 9)
        add(card("MORE SYSTEM TOOLS", "Knowledge graph, sports tracking, skills and the Vortex remain available here.",
            "spark", "#8FE9FF") { open("GRAPH") }, 10)
        add(row(
            card("Knowledge Graph", "Explore linked information", "trend") { open("GRAPH") },
            card("Sports", "Matches and scorecards", "trend") { open("SPORTS") }
        ), 9)
        add(row(
            card("Skills", "Installed capabilities", "spark") { open("SKILLS") },
            card("Vortex", "Background automation", "swirl") { open("VORTEX") }
        ), 9)
    }

'''
source = source.replace(home_marker, agents_method + home_marker)

if source == original:
    sys.exit("ERROR: No changes were produced.")

backup = TARGET.with_name(TARGET.name + ".phase1-backup-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
backup.write_text(original, encoding="utf-8")
TARGET.write_text(source, encoding="utf-8")
print("SUCCESS: Phase 1 navigation patch applied.")
print(f"Backup: {backup}")
print("Changed: HudActivity.kt only.")
print("Next: run git diff --check and inspect git diff before committing.")
