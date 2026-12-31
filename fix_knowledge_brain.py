from pathlib import Path
import sys
import shutil
from datetime import datetime

p = Path("app/src/main/java/com/jarvis/wakeword/Brain.kt")

if not p.exists():
    sys.exit("ERROR: Brain.kt not found.")

src = p.read_text()

broken = '+ "\n" + JarvisKnowledge.search(context, prompt)'
fixed  = '+ "\\n" + JarvisKnowledge.search(context, prompt)'

count = src.count(broken)

if count != 2:
    sys.exit(f"ERROR: Expected 2 malformed strings; found {count}. No changes made.")

backup = p.with_name(
    f"Brain.kt.before-knowledge-fix-{datetime.now():%Y%m%d-%H%M%S}"
)
shutil.copy2(p, backup)

updated = src.replace(broken, fixed)

if updated.count(fixed) != 2:
    sys.exit("ERROR: Verification failed. Original file preserved.")

p.write_text(updated)

print("SUCCESS: Both Kotlin string errors fixed.")
print("Online and offline Knowledge Brain integrations preserved.")
print(f"Backup: {backup}")
