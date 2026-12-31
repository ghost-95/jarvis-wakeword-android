package com.jarvis.wakeword

/** Encrypted storage. [read] gives "" when the value is missing or cannot be decrypted. */
interface SecretBox {
    fun has(name: String): Boolean
    fun read(name: String): String
    fun write(name: String, value: String): Boolean
}

/** The old plain-text place keys used to be kept in. */
interface PlainBox {
    fun read(name: String): String
    fun remove(name: String)
}

enum class KeyState { MISSING, READY, UNREADABLE, NOT_SECURED }

/** One way to reach a secret key. Plain Kotlin, so it can be tested. */
class KeyRing(private val sealed: SecretBox, private val plain: PlainBox) {

    /** Moves an old plain key into encrypted storage. The plain copy goes only after a good read back. */
    fun get(name: String): String {
        val old = plain.read(name).trim()
        if (old.isEmpty()) return sealed.read(name)
        if (seal(name, old)) plain.remove(name)
        return old
    }

    /** A blank value deletes the key. False means nothing was changed. */
    fun set(name: String, value: String): Boolean {
        val wanted = value.trim()
        val done = if (wanted.isEmpty()) runCatching { sealed.write(name, "") }.getOrDefault(false)
        else seal(name, wanted)
        if (done) plain.remove(name)
        return done
    }

    fun state(name: String): KeyState {
        val value = get(name)
        return when {
            plain.read(name).isNotBlank() -> KeyState.NOT_SECURED
            value.isNotBlank() -> KeyState.READY
            sealed.has(name) -> KeyState.UNREADABLE
            else -> KeyState.MISSING
        }
    }

    private fun seal(name: String, value: String) =
        runCatching { sealed.write(name, value) && sealed.read(name) == value }.getOrDefault(false)
}
