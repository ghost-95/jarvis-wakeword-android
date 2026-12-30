from pathlib import Path
import re
import sys
import shutil
from datetime import datetime

brain = Path("app/src/main/java/com/jarvis/wakeword/Brain.kt")
knowledge = Path("app/src/main/java/com/jarvis/wakeword/JarvisKnowledge.kt")

if not brain.exists() or not knowledge.exists():
    sys.exit("ERROR: Brain.kt or JarvisKnowledge.kt is missing. No changes made.")

source = brain.read_text()

# Repair both broken standalone unary-plus expressions.
pattern = re.compile(
    r'val recalled = JarvisRecall\.build\(context, prompt\)\s*'
    r'\+\s*JarvisKnowledge\.search\(context, prompt\)'
)

matches = pattern.findall(source)
if len(matches) != 2:
    sys.exit(f"ERROR: Expected 2 broken integrations, found {len(matches)}. No changes made.")

backup = brain.with_name(
    f"Brain.kt.backup-knowledge-fix-{datetime.now():%Y%m%d-%H%M%S}"
)
shutil.copy2(brain, backup)

replacement = (
    'val recalled = JarvisRecall.build(context, prompt) + '
    '"\\n" + JarvisKnowledge.search(context, prompt)'
)

updated = pattern.sub(replacement, source)

if updated.count('JarvisKnowledge.search(context, prompt)') != 2:
    sys.exit("ERROR: Verification failed. Original file preserved.")

brain.write_text(updated)

print("SUCCESS: Fixed both Knowledge Brain integrations.")
print("Offline and online retrieval now combine memory and document context.")
print(f"Backup: {backup}")
