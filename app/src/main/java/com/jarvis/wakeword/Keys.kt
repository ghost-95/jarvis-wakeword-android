package com.jarvis.wakeword

import android.content.Context

/** The Gemini and Tavily keys. Every screen and service reads and saves them here. */
object Keys {

    private fun ring(context: Context) = KeyRing(
        object : SecretBox {
            override fun has(name: String) = Vault.has(context, name)
            override fun read(name: String) = Vault.get(context, name)
            override fun write(name: String, value: String) = Vault.put(context, name, value)
        },
        object : PlainBox {
            override fun read(name: String) = Brain.prefs(context).getString(name, "").orEmpty()
            override fun remove(name: String) {
                Brain.prefs(context).edit().remove(name).apply()
            }
        }
    )

    @Synchronized
    fun get(context: Context, name: String): String = ring(context).get(name)

    @Synchronized
    fun set(context: Context, name: String, value: String): Boolean = ring(context).set(name, value)

    fun has(context: Context, name: String) = get(context, name).isNotBlank()

    /** The AI services that have a usable key. */
    fun ready(context: Context): Set<String> = buildSet {
        if (has(context, "gemini")) add("gemini")
        if (Providers.groqReady(context)) add("groq")
        if (Providers.brainReady(context)) add("openrouter")
        if (Vault.has(context, "claude")) add("claude")
        if (Vault.has(context, "openai")) add("openai")
    }
}
