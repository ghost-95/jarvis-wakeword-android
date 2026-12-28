from pathlib import Path
import shutil
import sys

ROOT = Path("app/src/main/java/com/jarvis/wakeword")
tools = ROOT / "Tools.kt"
hub = ROOT / "AgentHub.kt"
sentinel = ROOT / "Sentinel.kt"

if not tools.exists() or not hub.exists():
    sys.exit("ERROR: Required source files not found. No changes made.")

t = tools.read_text()
h = hub.read_text()

tool_anchor = "        // 1. Calculator"
hub_anchor = '        Agent("BRIEF",'

if "Sentinel.handle(context, message)" in t or sentinel.exists():
    sys.exit("SENTINEL already appears to be installed. No changes made.")

if tool_anchor not in t or hub_anchor not in h:
    sys.exit("ERROR: Source anchors did not match. No changes made.")

sentinel_code = r'''package com.jarvis.wakeword

import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings

/**
 * Read-only device security checks.
 * Does not change settings, inspect private files, or disable services.
 */
object Sentinel {

    data class Check(
        val name: String,
        val safe: Boolean,
        val detail: String
    )

    fun checks(context: Context): List<Check> {
        val resolver = context.contentResolver

        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE)
            as KeyguardManager
        val secure = runCatching { keyguard.isDeviceSecure }.getOrDefault(false)

        val developer = Settings.Global.getInt(
            resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0
        ) == 1

        val usbDebug = Settings.Global.getInt(
            resolver, Settings.Global.ADB_ENABLED, 0
        ) == 1

        val accessibility = Settings.Secure.getString(
            resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty().split(':').filter { it.isNotBlank() }

        val connectivity =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val vpn = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

        return listOf(
            Check(
                "Screen lock",
                secure,
                if (secure) "Secure screen lock is configured."
                else "No secure screen lock detected. Set a PIN, password or pattern."
            ),
            Check(
                "USB debugging",
                !usbDebug,
                if (usbDebug) "USB debugging is enabled. Turn it off when not needed."
                else "USB debugging is off."
            ),
            Check(
                "Developer options",
                !developer,
                if (developer) "Developer options are enabled. Review settings."
                else "Developer options are off."
            ),
            Check(
                "VPN connection",
                vpn,
                if (vpn) "A VPN transport is active. This does not prove the VPN is trustworthy."
                else "No active VPN transport detected."
            ),
            Check(
                "Accessibility services",
                accessibility.isEmpty(),
                if (accessibility.isEmpty()) "No enabled accessibility services detected."
                else "${accessibility.size} enabled service(s). Review each one and disable anything you do not trust."
            )
        )
    }

    fun score(context: Context): Int {
        val all = checks(context)
        val weighted = all.mapIndexed { index, check ->
            when (index) {
                0 -> if (check.safe) 30 else 0
                1 -> if (check.safe) 25 else 0
                2 -> if (check.safe) 10 else 0
                3 -> if (check.safe) 10 else 5
                else -> if (check.safe) 25 else 5
            }
        }.sum()
        return weighted.coerceIn(0, 100)
    }

    fun report(context: Context): String {
        val all = checks(context)
        val points = score(context)
        val details = all.joinToString("\n") {
            "${if (it.safe) "✓" else "!"} ${it.name}: ${it.detail}"
        }
        return "DEVICE SECURITY REVIEW — $points/100\n\n$details\n\n" +
            "This is a basic settings review, not a malware scan or a guarantee that the device is secure."
    }

    fun handle(context: Context, message: String): Pair<String, String>? {
        val text = message.trim().trimEnd('.', '!', '?')
        val request = Regex(
            "^(?:please )?(?:run )?(?:a )?(?:security check|device security|security report|sentinel)$",
            RegexOption.IGNORE_CASE
        )
        if (!request.matches(text)) return null
        return "SENTINEL" to report(context)
    }
}
'''

try:
    shutil.copy2(tools, str(tools) + ".phase3-backup")
    shutil.copy2(hub, str(hub) + ".phase3-backup")

    t = t.replace(
        tool_anchor,
        '        Sentinel.handle(context, message)?.let { return it }\n\n' + tool_anchor,
        1
    )

    h = h.replace(
        hub_anchor,
        '''        Agent("SENTINEL", "Device security", Color.rgb(100, 220, 170),
            "security check", "Run a security check",
            "security score") { "${Sentinel.score(it)}/100" },
''' + hub_anchor,
        1
    )

    sentinel.write_text(sentinel_code)
    tools.write_text(t)
    hub.write_text(h)

    # Basic structural checks before keeping the changes
    assert "Sentinel.handle(context, message)" in tools.read_text()
    assert '"SENTINEL"' in hub.read_text()
    assert "object Sentinel" in sentinel.read_text()
    assert "isDeviceSecure" in sentinel.read_text()

    print("PHASE 3 INSTALLED")
    print("Created: Sentinel.kt")
    print("Updated: Tools.kt")
    print("Updated: AgentHub.kt")
    print("Backups: *.phase3-backup")
    print("Next: commit and push the changes.")

except Exception as exc:
    for original in (tools, hub):
        backup = Path(str(original) + ".phase3-backup")
        if backup.exists():
            shutil.copy2(backup, original)
    if sentinel.exists():
        sentinel.unlink()
    sys.exit(f"ERROR: {exc}. Original files restored where possible.")
