package com.jarvis.wakeword

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import java.io.File

/** A language model that runs on the phone, for when there is no internet or for privacy. */
object Offline {

    private var engine: Engine? = null

    private fun model(context: Context) = File(context.filesDir, "offline.litertlm")

    fun ready(context: Context) = model(context).exists()

    /** True when answers should come from the phone. */
    fun active(context: Context): Boolean {
        if (!ready(context)) return false
        if (Brain.prefs(context).getBoolean("offline", false)) return true
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.getNetworkCapabilities(manager.activeNetwork)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
    }

    fun status(context: Context): String {
        if (!ready(context)) return "No offline model yet. Say: import offline model."
        val forced = Brain.prefs(context).getBoolean("offline", false)
        return "Offline model installed. " +
            if (forced) "Offline mode is on." else "It is used only when there is no internet."
    }

    /** Copies the chosen model file into the app. Call from a background thread. */
    fun install(context: Context, source: Uri): String {
        val part = File(context.filesDir, "offline.part")
        return runCatching {
            context.contentResolver.openInputStream(source)!!.use { input ->
                part.outputStream().use { input.copyTo(it, 1 shl 20) }
            }
            // Model files begin with this marker
            val head = ByteArray(8)
            part.inputStream().use { it.read(head) }
            if (String(head) != "LITERTLM" || part.length() < 100_000_000) {
                part.delete()
                return "That is not a complete .litertlm model file."
            }
            unload()
            model(context).delete()
            check(part.renameTo(model(context))) { "could not save the file" }
            "Offline model installed. You can delete the copy in Downloads."
        }.getOrElse {
            part.delete()
            "Import failed: ${it.message}. Check there is 3 GB of free space."
        }
    }

    @Synchronized
    fun unload() {
        runCatching { engine?.close() }
        engine = null
    }

    private fun load(context: Context): Engine {
        engine?.let { return it }
        var failure: Throwable? = null
        // The graphics chip is much faster; the processor is the fallback
        for (backend in listOf(Backend.GPU(), Backend.CPU())) {
            try {
                val made = Engine(
                    EngineConfig(
                        modelPath = model(context).absolutePath,
                        backend = backend,
                        cacheDir = context.cacheDir.path
                    )
                )
                made.initialize()
                engine = made
                return made
            } catch (e: Throwable) {
                failure = e
            }
        }
        throw IllegalStateException(failure?.message ?: "the model could not load")
    }

    @Synchronized
    fun ask(context: Context, system: String, prompt: String): String {
        return try {
            load(context).createConversation(
                ConversationConfig(systemInstruction = Contents.of(system))
            ).use { it.sendMessage(prompt).toString().trim() }
        } catch (e: Throwable) {
            unload()
            "The offline model failed: ${e.message}"
        }
    }
}
