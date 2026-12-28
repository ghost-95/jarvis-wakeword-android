from pathlib import Path
import shutil
import sys

path = Path("app/src/main/java/com/jarvis/wakeword/HudActivity.kt")
if not path.exists():
    sys.exit("ERROR: HudActivity.kt not found.")

src = path.read_text()
out = src

changes = [
(
'''    private fun u(v: Number) = (v.toFloat() * k).toInt()
''',
'''    private fun u(v: Number) = (v.toFloat() * k).toInt()

    // Keep content margins usable on narrow phones and large displays.
    private fun responsiveSide(v: Number): Int =
        minOf(u(v), HudDesign.dp(this, 24))
'''
),
(
'''    private fun add(view: View, top: Number = 10, side: Number = 18, height: Int = -2) =
        body.addView(view, LinearLayout.LayoutParams(-1, height).apply {
            topMargin = u(top); marginStart = u(side); marginEnd = u(side)
        })
''',
'''    private fun add(view: View, top: Number = 10, side: Number = 18, height: Int = -2) =
        body.addView(view, LinearLayout.LayoutParams(-1, height).apply {
            topMargin = u(top)
            marginStart = responsiveSide(side)
            marginEnd = responsiveSide(side)
        })
'''
),
(
'''        window.statusBarColor = argb("#0A1420")
        window.navigationBarColor = argb("#070E18")
''',
'''        // Draw edge-to-edge; the root view applies safe system-bar insets.
        window.statusBarColor = 0x00000000
        window.navigationBarColor = 0x00000000
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
'''
),
(
'''            fitsSystemWindows = true
            addView(header)
''',
'''            fitsSystemWindows = false
            clipChildren = false
            clipToPadding = false
            addView(header)
'''
),
(
'''        root = FrameLayout(this).apply { addView(screenView) }
        setContentView(root)
        render()
''',
'''        root = FrameLayout(this).apply {
            setBackgroundColor(argb("#070E18"))
            clipChildren = false
            clipToPadding = false
            addView(screenView, FrameLayout.LayoutParams(-1, -1))

            // Respect camera cutouts, status bar and navigation/gesture area.
            setOnApplyWindowInsetsListener { view, insets ->
                val left = insets.systemWindowInsetLeft
                val top = insets.systemWindowInsetTop
                val right = insets.systemWindowInsetRight
                val bottom = insets.systemWindowInsetBottom
                view.setPadding(left, top, right, bottom)
                insets
            }
        }
        setContentView(root)
        root.requestApplyInsets()
        render()
'''
)
]

for old, new in changes:
    count = out.count(old)
    if count != 1:
        sys.exit("STOP: Expected one exact source match; found %d:\\n%s" % (count, old[:220]))
    out = out.replace(old, new, 1)

backup = path.with_suffix(".kt.phase2-backup")
shutil.copy2(path, backup)
path.write_text(out)

checks = [
    "private fun responsiveSide",
    "marginStart = responsiveSide(side)",
    "View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN",
    "View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION",
    "setOnApplyWindowInsetsListener"
]
missing = [x for x in checks if x not in out]
if missing:
    shutil.copy2(backup, path)
    sys.exit("ERROR: Verification failed; original restored: " + ", ".join(missing))

print("SUCCESS: Phase 2 responsive foundation applied.")
print("Added safe-area insets and adaptive horizontal margins.")
print("Preserved existing screen content and backend code.")
print("Backup:", backup)
