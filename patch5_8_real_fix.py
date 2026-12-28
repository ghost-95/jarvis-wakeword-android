from pathlib import Path
import shutil
import sys

BASE = Path("app/src/main/java/com/jarvis/wakeword")
HUD = BASE / "HudActivity.kt"
BRAIN = BASE / "Brain.kt"
PROVIDERS = BASE / "Providers.kt"

files = [HUD, BRAIN, PROVIDERS]
for p in files:
    if not p.exists():
        sys.exit(f"ERROR: Missing {p}")

original = {p: p.read_text() for p in files}
updated = dict(original)

def replace_once(path, old, new, label):
    s = updated[path]
    count = s.count(old)
    if count != 1:
        raise RuntimeError(f"{label}: expected one match, found {count}")
    updated[path] = s.replace(old, new, 1)

def replace_between(path, start, end, new, label):
    s = updated[path]
    a = s.find(start)
    if a < 0:
        raise RuntimeError(f"{label}: start marker missing")
    b = s.find(end, a + len(start))
    if b < 0:
        raise RuntimeError(f"{label}: end marker missing")
    updated[path] = s[:a] + new + s[b:]

try:
    # -------------------------------------------------
    # 1. FIX MULTI-FILE GEMINI ROUTING
    # -------------------------------------------------

    replace_once(
        BRAIN,
        '''        if (file == null) {
            val turns = history.takeLast(if (quick) 4 else 16)''',
        '''        if (file == null && files.isEmpty()) {
            val turns = history.takeLast(if (quick) 4 else 16)''',
        "multi-file provider routing"
    )

    # -------------------------------------------------
    # 2. MAKE THE 20-FILE PICKER HONEST
    # -------------------------------------------------

    replace_once(
        HUD,
        '''        val selected = uris.distinct().take(20)
        if (selected.isEmpty()) return

        fileChip.text = "Preparing ${selected.size} file(s)…"''',
        '''        val allSelected = uris.distinct()
        if (allSelected.isEmpty()) return

        val selected = allSelected.take(20)
        if (allSelected.size > 20) {
            show(
                "Attachment limit",
                "You selected ${allSelected.size} files. The first 20 will be attached."
            )
        }

        fileChip.text = "Preparing ${selected.size} file(s)…"''',
        "attachment selection limit"
    )

    # -------------------------------------------------
    # 3. IMPROVE LEFT DRAWER QUICK ACCESS
    # -------------------------------------------------

    replace_once(
        HUD,
        '''        GROUPS.forEach { (groupName, pages) ->''',
        '''        panel.addView(text("QUICK ACCESS", 10f, "#5BCBEF", true).apply {
            setPadding(u(5), u(13), 0, u(8))
        })

        val quickAccess = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        listOf("HOME", "CHAT", "SEARCH", "SPORTS").forEach { page ->
            quickAccess.addView(
                text(page, 9.5f, if (tab == page) "#04131C" else "#C2D3E1", true).apply {
                    gravity = Gravity.CENTER
                    background = if (tab == page)
                        shape("#63DCFF", "#A8EEFF", 7)
                    else
                        shape("#102538", "#29465D", 7)
                    setPadding(u(3), u(11), u(3), u(11))
                    setOnClickListener {
                        dialog.dismiss()
                        open(page)
                    }
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = u(5)
                }
            )
        }

        panel.addView(
            quickAccess,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = u(7)
            }
        )

        GROUPS.forEach { (groupName, pages) ->''',
        "drawer quick access"
    )

    # -------------------------------------------------
    # 4. IMPROVE SOURCE BUTTON IN CHAT
    # -------------------------------------------------

    replace_between(
        HUD,
        "    private fun chatScreen() {",
        "    private fun missionScreen(",
        '''    private fun chatScreen() {
        subtitle.text = "CHAT • TEXT AND VOICE IN ONE PLACE"
        val lines = Brain.log.takeLast(100)

        if (lines.isEmpty()) {
            add(card("No messages yet", "Type below, or tap the microphone.", "chat"), 10)
        }

        lines.forEach { line ->
            val mine = line.startsWith("YOU: ")
            val full = line.substringBefore('\\\\u0002')
                .removePrefix("YOU: ")
                .removePrefix("JARVIS: ")

            val sourceIndex = if (mine) -1 else full.indexOf("\\\\n\\\\nSource")
            val words = if (sourceIndex >= 0) full.substring(0, sourceIndex) else full
            val sources = if (sourceIndex >= 0) full.substring(sourceIndex).trim() else ""

            val bubble = text(words, 13.5f).apply {
                background = shape(
                    if (mine) "#12354A" else "#0E1D2C",
                    if (mine) "#3C86A8" else "#27445A",
                    12
                )
                setPadding(u(14), u(12), u(14), u(12))
                setTextIsSelectable(true)
            }

            body.addView(
                bubble,
                LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = if (mine) Gravity.END else Gravity.START
                    topMargin = u(8)
                    marginStart = u(if (mine) 70 else 18)
                    marginEnd = u(if (mine) 18 else 40)
                }
            )

            if (sources.isNotEmpty()) {
                val sourceButton = text("↗  VIEW SOURCES", 10.5f, "#8FE9FF", true).apply {
                    gravity = Gravity.CENTER
                    background = shape("#10283B", "#35708F", 8)
                    setPadding(u(13), u(9), u(13), u(9))
                    setOnClickListener {
                        show("Verified sources and references", sources)
                    }
                }

                body.addView(
                    sourceButton,
                    LinearLayout.LayoutParams(-2, -2).apply {
                        marginStart = u(18)
                        topMargin = u(5)
                    }
                )
            }
        }

        if (busy) {
            add(text(Brain.stage.ifEmpty { "JARVIS is working…" }, 12f, "#8FA6BA"), 10)
        }

        if (!input.hasFocus()) {
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

''',
        "chat source presentation"
    )

    # -------------------------------------------------
    # 5. REPLACE PLAIN SCORECARD ROWS WITH FORMATTED UI
    # -------------------------------------------------

    replace_between(
        HUD,
        "        fun section(name: String, lines: List<String>) {",
        "        var refreshTask: Runnable? = null",
        '''        fun section(name: String, lines: List<String>) {
            if (lines.isEmpty()) return

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = shape("#0D1E2D", "#25435A", 12)
                setPadding(u(13), u(12), u(13), u(12))
            }

            card.addView(
                text(name.uppercase(), 10.5f, "#63D9F5", true).apply {
                    setPadding(0, 0, 0, u(10))
                    letterSpacing = 0.07f
                }
            )

            lines.forEachIndexed { index, line ->
                val clean = line.trim()
                if (clean.isEmpty()) return@forEachIndexed

                val divider = View(this).apply {
                    setBackgroundColor(argb("#20394D"))
                }

                if (index > 0) {
                    card.addView(
                        divider,
                        LinearLayout.LayoutParams(-1, maxOf(1, u(1))).apply {
                            topMargin = u(4)
                            bottomMargin = u(4)
                        }
                    )
                }

                val colon = clean.indexOf(':')
                val columns = clean.split(Regex("\\\\\\\\s{2,}"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                when {
                    colon in 1 until clean.lastIndex -> {
                        val label = clean.substring(0, colon).trim()
                        val value = clean.substring(colon + 1).trim()

                        val statRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(u(2), u(6), u(2), u(6))
                        }

                        statRow.addView(
                            text(label, 10.5f, "#91AFC4", true),
                            LinearLayout.LayoutParams(0, -2, 1.1f)
                        )

                        statRow.addView(
                            text(value, 11.5f, "#E2F2FC", true).apply {
                                gravity = Gravity.END
                                setTextIsSelectable(true)
                            },
                            LinearLayout.LayoutParams(0, -2, 1.4f)
                        )

                        card.addView(statRow)
                    }

                    columns.size >= 2 -> {
                        val statRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(u(2), u(6), u(2), u(6))
                        }

                        columns.forEachIndexed { cellIndex, value ->
                            val weight = if (cellIndex == 0) 1.5f else 1f

                            statRow.addView(
                                text(
                                    value,
                                    if (cellIndex == 0) 10.5f else 10f,
                                    if (cellIndex == 0) "#E2F2FC" else "#AFC7D8",
                                    cellIndex == 0
                                ).apply {
                                    setTextIsSelectable(true)
                                    maxLines = 3
                                },
                                LinearLayout.LayoutParams(0, -2, weight).apply {
                                    marginStart = if (cellIndex == 0) 0 else u(5)
                                }
                            )
                        }

                        card.addView(statRow)
                    }

                    else -> {
                        card.addView(
                            text(clean, 11.5f, "#D0E0EB").apply {
                                setPadding(u(2), u(6), u(2), u(6))
                                setTextIsSelectable(true)
                            }
                        )
                    }
                }
            }

            content.addView(
                card,
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = u(10)
                }
            )
        }

''',
        "formatted scorecard sections"
    )

    # -------------------------------------------------
    # 6. DISPLAY THE FRESHER SCORE SUMMARY
    # -------------------------------------------------

    replace_once(
        HUD,
        '''                    scoreHero.getChildAt(1).let { (it as? TextView)?.text =
                        game.score.ifBlank { "Detailed statistics loaded below" }
                    }''',
        '''                    val freshScore = lines.take(2).joinToString("\\\\n")
                        .ifBlank { game.score }

                    scoreHero.getChildAt(1).let { view ->
                        (view as? TextView)?.text =
                            freshScore.ifBlank { "Detailed statistics loaded below" }
                    }''',
        "scorecard live summary"
    )

    # -------------------------------------------------
    # 7. LONG-RESPONSE SPEECH CHUNKING
    # -------------------------------------------------

    replace_between(
        PROVIDERS,
        "    private fun chunks(text: String): List<String> {",
        "    fun speak(context: Context, text: String, done: () -> Unit, failed: () -> Unit) {",
        '''    private fun chunks(text: String): List<String> {
        val parts = mutableListOf<String>()
        var current = StringBuilder()

        val source = text.take(60000)
        val sentences = source.split(Regex("(?<=[.!?\\\\\\\\u0964])\\\\\\\\s+|\\\\\\\\n+"))

        fun flush() {
            val value = current.toString().trim()
            if (value.isNotEmpty()) parts.add(value)
            current = StringBuilder()
        }

        for (sentence in sentences) {
            var remaining = sentence.trim()
            if (remaining.isEmpty()) continue

            while (remaining.length > 2400) {
                var cut = remaining.lastIndexOf(' ', 2400)
                if (cut < 1200) cut = 2400

                val piece = remaining.substring(0, cut).trim()
                if (piece.isNotEmpty()) {
                    if (current.isNotEmpty()) flush()
                    parts.add(piece)
                }

                remaining = remaining.substring(cut).trim()
            }

            if (remaining.isEmpty()) continue

            if (current.isNotEmpty() &&
                current.length + remaining.length + 1 > 2400
            ) {
                flush()
            }

            if (current.isNotEmpty()) current.append(' ')
            current.append(remaining)
        }

        flush()
        return parts
    }

''',
        "long speech chunking"
    )

    replace_once(
        PROVIDERS,
        "            val pieces = text.take(20000).chunked(3000)",
        "            val pieces = chunks(text)",
        "Android TTS long response"
    )

    replace_once(
        HUD,
        "        val clean = words.substringBefore('\\\\u0002').substringBefore(\"\\\\n\\\\nSource\").take(20000)",
        "        val clean = words.substringBefore('\\\\u0002').substringBefore(\"\\\\n\\\\nSource\").take(60000)",
        "HUD speech response limit"
    )

    # -------------------------------------------------
    # VALIDATE BEFORE WRITING
    # -------------------------------------------------

    if "if (file == null && files.isEmpty())" not in updated[BRAIN]:
        raise RuntimeError("Multi-file routing fix was not applied.")

    if "VIEW SOURCES" not in updated[HUD]:
        raise RuntimeError("Source button missing.")

    if "QUICK ACCESS" not in updated[HUD]:
        raise RuntimeError("Drawer quick access missing.")

    if "formatted scorecard" in updated[HUD]:
        raise RuntimeError("Unexpected placeholder found.")

    if "val pieces = chunks(text)" not in updated[PROVIDERS]:
        raise RuntimeError("Long TTS update missing.")

    # Create backups, then write all three files
    for p in files:
        backup = p.with_suffix(p.suffix + ".patch5-8-backup")
        if not backup.exists():
            shutil.copy2(p, backup)

    for p in files:
        p.write_text(updated[p])

    print("SUCCESS: Patch 5–8 applied.")
    print("1. Multi-file requests now use the Gemini attachment pipeline.")
    print("2. Drawer now includes quick access.")
    print("3. Sources remain behind a dedicated button.")
    print("4. Long TTS responses use safer sequential chunks.")
    print("5. Match scorecard now uses formatted statistic rows.")
    print("6. Fresh score summary is displayed after loading.")
    print("Backups created beside the original Kotlin files.")

except Exception as error:
    for p in files:
        p.write_text(original[p])
    print("ERROR:", error)
    print("All original Kotlin files restored. Nothing was partially applied.")
    sys.exit(1)
