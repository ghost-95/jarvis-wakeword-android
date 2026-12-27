package com.jarvis.wakeword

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
