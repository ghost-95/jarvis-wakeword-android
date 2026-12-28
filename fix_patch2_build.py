from pathlib import Path
import shutil
import sys

p = Path("app/src/main/java/com/jarvis/wakeword/HudActivity.kt")
s = p.read_text()
original = s

def replace(old, new, label):
    global s
    n = s.count(old)
    if n != 1:
        raise RuntimeError(f"{label}: expected one match, found {n}")
    s = s.replace(old, new, 1)

try:
    # Declare the callback before the UI buttons reference it.
    replace(
        '        val actions = LinearLayout(this).apply {\n',
        '        lateinit var loadScorecard: () -> Unit\n'
        '        val actions = LinearLayout(this).apply {\n',
        "scorecard callback declaration"
    )

    # Replace the local function declaration with a callback assignment.
    replace(
        '        fun loadScorecard() {\n',
        '        loadScorecard = {\n',
        "scorecard callback assignment"
    )

    # Repair the malformed multiline Kotlin string.
    malformed = '''                        "The detailed scorecard is not available right now.
${it.message.orEmpty()}

${game.score}
${game.state}"'''
    corrected = '''                        "The detailed scorecard is not available right now.\\\\n" +
                            "${it.message.orEmpty()}\\\\n\\\\n${game.score}\\\\n${game.state}"'''
    replace(malformed, corrected, "scorecard error message")

    # Ensure callback invocation is valid.
    if 'setOnClickListener { loadScorecard() }' not in s:
        raise RuntimeError("Refresh button callback not found.")

    if 'loadScorecard = {' not in s:
        raise RuntimeError("Scorecard callback assignment missing.")

    if s.count('loadScorecard()') < 2:
        raise RuntimeError("Expected refresh and initial scorecard calls.")

    backup = p.with_suffix(".pre-build-fix")
    if not backup.exists():
        shutil.copy2(p, backup)

    p.write_text(s)

    # Confirm the broken literal newline is gone.
    check = p.read_text()
    if malformed in check:
        raise RuntimeError("Malformed string remains.")

    print("SUCCESS: Scorecard callback scope fixed.")
    print("SUCCESS: Multiline error string fixed.")
    print("Backup:", backup)
    print("Now commit and push the repair.")

except Exception as e:
    p.write_text(original)
    print("ERROR:", e)
    print("Original HudActivity.kt restored. Nothing to commit.")
    sys.exit(1)
