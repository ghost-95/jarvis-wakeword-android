package com.jarvis.offline

enum class OfflineMode { ONLINE, HYBRID, OFFLINE }

interface ConnectivityProbe { fun isOnline(): Boolean }

class ModeController(private val probe: ConnectivityProbe, private val forced: OfflineMode? = null) {
    fun current(): OfflineMode = forced ?: when {
        probe.isOnline() -> OfflineMode.ONLINE
        else -> OfflineMode.OFFLINE
    }

    fun capabilities(): Set<String> = when (current()) {
        OfflineMode.ONLINE -> setOf("cloud_ai", "search", "connected_services", "local_speech", "memory")
        OfflineMode.HYBRID -> setOf("local_memory", "local_commands", "local_speech", "cloud_reasoning_on_demand")
        OfflineMode.OFFLINE -> setOf("local_speech", "basic_assistant", "stored_knowledge", "supported_phone_ops")
    }

    fun canUseCloud(): Boolean = current() != OfflineMode.OFFLINE
}
