from pathlib import Path
import re
import shutil
import sys

p = Path("app/src/main/java/com/jarvis/wakeword/Providers.kt")

if not p.exists():
    sys.exit("ERROR: Providers.kt not found.")

source = p.read_text()

backup = p.with_name("Providers.kt.build-fix-backup")
if not backup.exists():
    shutil.copy2(p, backup)

try:
    # Find every duplicate lastVoice property.
    pattern = re.compile(
        r'(?m)^[ \t]*@Volatile[ \t]*\n'
        r'[ \t]*var lastVoice(?:[ \t]*:[ \t]*String)?'
        r'[ \t]*=[ \t]*"[^"]*"[ \t]*\n'
        r'[ \t]*private set[ \t]*'
    )

    matches = list(pattern.finditer(source))

    if not matches:
        raise RuntimeError("Could not find the lastVoice property.")

    # Keep exactly one declaration.
    replacement = (
        '    @Volatile\n'
        '    var lastVoice = "Phone voice"\n'
        '        private set'
    )

    result = []
    previous = 0

    for index, match in enumerate(matches):
        result.append(source[previous:match.start()])
        result.append(replacement if index == 0 else "")
        previous = match.end()

    result.append(source[previous:])
    source = "".join(result)

    # Repair the literal backslash-n in the voice test branch.
    source, changed = re.subn(
        r'("voice"\s*->\s*"Phone text-to-speech is active\.")'
        r'\\n[ \t]*("brain"\s*->)',
        r'\1\n            \2',
        source,
        count=1
    )

    if changed != 1:
        raise RuntimeError("Could not safely repair the voice test branch.")

    # Verify the repaired Kotlin source.
    remaining = list(pattern.finditer(source))
    if len(remaining) != 1:
        raise RuntimeError(
            f"Expected one lastVoice property, found {len(remaining)}."
        )

    if re.search(r'"Phone text-to-speech is active\."\\n', source):
        raise RuntimeError("Malformed voice test line still exists.")

    if '"brain" -> "PASS: "' not in source:
        raise RuntimeError("Brain test branch was not preserved.")

    p.write_text(source)

    print("SUCCESS: Providers.kt repaired.")
    print(f"Removed {len(matches) - 1} duplicate lastVoice declaration(s).")
    print("Fixed the malformed voice test branch.")
    print("Phone TTS preserved.")
    print("Other API integrations and credentials untouched.")

except Exception as error:
    shutil.copy2(backup, p)
    print("ERROR:", error)
    print("Original Providers.kt restored from backup.")
    sys.exit(1)
