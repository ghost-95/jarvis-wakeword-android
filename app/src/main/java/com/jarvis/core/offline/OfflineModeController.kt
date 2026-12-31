package com.jarvis.core.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class NetworkMode { ONLINE, HYBRID, OFFLINE }

class OfflineModeController(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _mode = MutableStateFlow(computeMode())
    val mode: StateFlow<NetworkMode> = _mode

    @Volatile private var manualOverride: NetworkMode? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { _mode.value = computeMode() }
        override fun onLost(network: Network) { _mode.value = computeMode() }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _mode.value = computeMode()
        }
    }

    fun startMonitoring() {
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    fun stopMonitoring() {
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

    fun setOverride(mode: NetworkMode?) {
        manualOverride = mode
        _mode.value = computeMode()
    }

    private fun computeMode(): NetworkMode {
        manualOverride?.let { return it }
        val active = cm.activeNetwork ?: return NetworkMode.OFFLINE
        val caps = cm.getNetworkCapabilities(active) ?: return NetworkMode.OFFLINE
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!hasInternet) return NetworkMode.OFFLINE
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return if (isMetered) NetworkMode.HYBRID else NetworkMode.ONLINE
    }
}
