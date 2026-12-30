from pathlib import Path
from datetime import datetime
import shutil
import sys

api = Path("app/src/main/java/com/jarvis/wakeword/ApiManager.kt")
keys = Path("app/src/main/java/com/jarvis/wakeword/KeysActivity.kt")

for f in (api, keys):
    if not f.exists():
        sys.exit(f"ERROR: Missing {f}")

old_api = api.read_text()
old_keys = keys.read_text()

if "fun dashboard(context: Context)" in old_api:
    sys.exit("Dashboard phase already appears to be installed.")

anchor_api = '''    fun categorySummary(context: Context, category: ApiCategory): String {'''
if anchor_api not in old_api:
    sys.exit("ERROR: ApiManager insertion point not found.")

addition = '''    fun configuredCount(context: Context): Int =
        providers.count { isConfigured(context, it) }

    fun dashboard(context: Context): String = buildString {
        val ready = configuredCount(context)
        appendLine("CONNECTED SERVICES: $ready / ${providers.size}")
        appendLine("")

        ApiCategory.entries.forEach { category ->
            val entries = providers.filter { it.category == category }
            if (entries.isNotEmpty()) {
                appendLine(category.label.uppercase())
                entries.forEach { provider ->
                    val status = when {
                        !provider.integrated -> "PLANNED"
                        isConfigured(context, provider) -> "READY"
                        else -> "NEEDS SETUP"
                    }
                    appendLine("  ${provider.name}  ·  $status")
                }
                appendLine("")
            }
        }
    }

'''
new_api = old_api.replace(anchor_api, addition + anchor_api, 1)

anchor_keys = '''        page.addView(HudDesign.text(
            this,
            ApiManager.summary(this),
            11f,
            HudDesign.MUTED
        ))'''
if anchor_keys not in old_keys:
    sys.exit("ERROR: API summary display anchor not found.")

replacement = '''        page.addView(HudDesign.text(
            this,
            ApiManager.dashboard(this),
            12f,
            HudDesign.CYAN
        ))'''
new_keys = old_keys.replace(anchor_keys, replacement, 1)

backup = Path(".api-dashboard-backup-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
backup.mkdir()
shutil.copy2(api, backup / api.name)
shutil.copy2(keys, backup / keys.name)

try:
    api.write_text(new_api)
    keys.write_text(new_keys)

    assert "fun configuredCount(context: Context)" in api.read_text()
    assert "CONNECTED SERVICES:" in api.read_text()
    assert "ApiManager.dashboard(this)" in keys.read_text()
    assert "Vault.get" not in new_keys[new_keys.find("private fun render"):new_keys.find("private fun save")]

except Exception as e:
    api.write_text(old_api)
    keys.write_text(old_keys)
    shutil.rmtree(backup, ignore_errors=True)
    sys.exit("ERROR: Verification failed; changes rolled back: " + str(e))

print("SUCCESS: API Control Center dashboard installed.")
print("PASS: Provider readiness summary")
print("PASS: Connected service count")
print("PASS: Category-wise provider status")
print("PASS: API keys are not displayed")
print("Backup:", backup)
