from pathlib import Path
import shutil
import sys

path = Path("app/src/main/java/com/jarvis/wakeword/HudActivity.kt")
if not path.exists():
    sys.exit("ERROR: HudActivity.kt not found.")

source = path.read_text()
updated = source

replacements = [
(
'''            "TASKS" to listOf("MISSIONS", "VORTEX", "FINANCE", "GRAPH", "CODE LAB"),
            "MEDIA" to listOf("SPORTS", "MUSIC", "OTT"),''',
'''            "TASKS" to listOf("MISSIONS", "VORTEX", "GRAPH", "CODE LAB"),
            "MEDIA" to listOf("SPORTS"),'''
),
(
'''private val NAMES = mapOf("VOICE" to "VOICE", "CHAT" to "CHAT", "VORTEX" to "AUTOPILOT", "MISSIONS" to "MISSIONS", "FINANCE" to "FINANCE",
            "GRAPH" to "GRAPH", "SECURITY" to "SECURITY")''',
'''private val NAMES = mapOf("VOICE" to "VOICE", "CHAT" to "CHAT", "VORTEX" to "AUTOPILOT",
            "MISSIONS" to "MISSIONS", "GRAPH" to "GRAPH", "SECURITY" to "SECURITY")'''
),
(
'''            "MUSIC" -> command(if (words.startsWith("play ", true)) words else "play $words")
''',
''
),
(
'''            "MUSIC" -> "Type a song or artist to play…"
            "OTT" -> "Ask what to watch…"
''',
''
),
(
'''            "MUSIC" -> musicScreen()
            "OTT" -> ottScreen()
''',
''
),
(
'''            pill("Vortex Center", "swirl", "#6FD6FF") { open("VORTEX") },
            pill("Filings", "doc", HudDesign.AMBER) { open("FINANCE") },
            pill("Memory Bank", "brain", "#9FB0FF") { open("MEMORY") }), 9, 14)''',
'''            pill("Vortex Center", "swirl", "#6FD6FF") { open("VORTEX") },
            pill("Memory Bank", "brain", "#9FB0FF") { open("MEMORY") }), 9, 14)'''
),
(
'''            else -> "Want a look at what is worth watching tonight?" to { open("OTT") }
''',
'''            else -> "Would you like me to review your active missions?" to { open("MISSIONS") }
'''
),
(
'''        add(row(pill("Sports", "trend", "#4FE3A8") { open("SPORTS") },
            pill("Music", "speaker", "#B58AFF") { open("MUSIC") },
            pill("OTT", "spark", HudDesign.AMBER) { open("OTT") }), 10, 14)''',
'''        add(row(pill("Sports", "trend", "#4FE3A8") { open("SPORTS") },
            pill("Universal Search", "search", HudDesign.CYAN) { open("SEARCH") },
            pill("Missions", "target", HudDesign.GREEN) { open("MISSIONS") }), 10, 14)'''
),
(
'''            "Financial intel" to { open("FINANCE") }, "Knowledge graph" to { open("GRAPH") },''',
'''            "Knowledge graph" to { open("GRAPH") },'''
),
(
'''        } else add(card("No links yet", "Run Filings or Insiders on a company first. The graph is built from real results.", "nodes") {
            open("FINANCE")
        }, 10)''',
'''        } else add(card("No links yet", "Build knowledge links by researching a topic or importing documents.", "nodes"), 10)'''
),
(
'''        chips("Explore graph" to { screen(GraphActivity::class.java) }, "Verify disclosures" to { open("FINANCE") },
            "Audit graph"''',
'''        chips("Explore graph" to { screen(GraphActivity::class.java) },
            "Audit graph"'''
)
]

for old, new in replacements:
    count = updated.count(old)
    if count != 1:
        sys.exit("STOP: Expected exactly one match, found %d:\n%s" % (count, old[:180]))
    updated = updated.replace(old, new, 1)

# Do not restore a removed tab from an older saved screen state.
old_tab = '''        tab = state?.getString("tab") ?: intent.getStringExtra("screen") ?: "HOME"'''
new_tab = '''        tab = (state?.getString("tab") ?: intent.getStringExtra("screen") ?: "HOME")
            .let { if (it in TABS) it else "HOME" }'''
if updated.count(old_tab) != 1:
    sys.exit("STOP: Could not safely locate initial tab selection.")
updated = updated.replace(old_tab, new_tab, 1)

backup = path.with_suffix(".kt.phase1-backup")
shutil.copy2(path, backup)
path.write_text(updated)

# Verify the removed destinations are no longer reachable from navigation.
checks = [
    '"FINANCE" to listOf',
    '"MUSIC" to listOf',
    '"OTT" to listOf',
    'pill("Filings"',
    'pill("Music"',
    'pill("OTT"',
    'open("FINANCE")',
    'open("MUSIC")',
    'open("OTT")'
]
remaining = [item for item in checks if item in updated]
if remaining:
    shutil.copy2(backup, path)
    sys.exit("ERROR: Verification failed; original file restored:\n" + "\n".join(remaining))

print("SUCCESS: Phase 1 navigation patch applied.")
print("Removed Financial, Music and OTT from visible navigation and dashboard shortcuts.")
print("Existing backend classes and stored settings were preserved.")
print("Legacy saved tabs now safely return to HOME.")
print("Backup:", backup)
