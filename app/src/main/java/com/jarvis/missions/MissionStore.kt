package com.jarvis.missions

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface MissionStore {
    fun save(m: Mission)
    fun load(id: String): Mission?
    fun list(): List<Mission>
    fun delete(id: String)
}

class FileMissionStore(private val dir: java.io.File) : MissionStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    init { dir.mkdirs() }
    private fun f(id: String) = java.io.File(dir, "$id.json")
    override fun save(m: Mission) { f(m.id).writeText(json.encodeToString(m)) }
    override fun load(id: String): Mission? =
        f(id).takeIf { it.exists() }?.let { runCatching { json.decodeFromString<Mission>(it.readText()) }.getOrNull() }
    override fun list(): List<Mission> = dir.listFiles { x -> x.extension == "json" }
        ?.mapNotNull { runCatching { json.decodeFromString<Mission>(it.readText()) }.getOrNull() } ?: emptyList()
    override fun delete(id: String) { f(id).delete() }
}
