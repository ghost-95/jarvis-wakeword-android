from pathlib import Path
import shutil
import sys

p = Path("app/src/main/java/com/jarvis/wakeword/WhisperSpeech.kt")

if not p.exists():
    sys.exit("ERROR: WhisperSpeech.kt not found.")

backup = p.with_name("WhisperSpeech.kt.recorder-backup")
if not backup.exists():
    shutil.copy2(p, backup)

try:
    s = p.read_text()

    old_import = "import java.util.concurrent.atomic.AtomicBoolean"
    new_import = """import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference"""

    if old_import not in s:
        raise RuntimeError("AtomicBoolean import anchor missing.")

    if "AtomicReference" not in s:
        s = s.replace(old_import, new_import, 1)

    old_decl = """        @Volatile
        var activeRecorder: AudioRecord? = null"""

    new_decl = """        val activeRecorder = AtomicReference<AudioRecord?>(null)"""

    if old_decl not in s:
        raise RuntimeError("Invalid recorder declaration not found.")

    s = s.replace(old_decl, new_decl, 1)

    s = s.replace("activeRecorder = recorder", "activeRecorder.set(recorder)")
    s = s.replace("activeRecorder = null", "activeRecorder.set(null)")
    s = s.replace("val current = activeRecorder", "val current = activeRecorder.get()")

    if "@Volatile" in s:
        raise RuntimeError("Unexpected @Volatile annotation remains.")

    if "val current = activeRecorder.get()" not in s:
        raise RuntimeError("Cancellation reference was not updated.")

    if s.count("activeRecorder.set(null)") != 2:
        raise RuntimeError("Recorder cleanup replacements incomplete.")

    p.write_text(s)

    print("SUCCESS: Whisper recorder concurrency fix applied.")
    print("Removed invalid local @Volatile annotation.")
    print("AtomicReference now protects recorder access.")
    print("Cancellation and cleanup retained.")

except Exception as e:
    shutil.copy2(backup, p)
    print("ERROR:", e)
    print("Original file restored.")
    sys.exit(1)
