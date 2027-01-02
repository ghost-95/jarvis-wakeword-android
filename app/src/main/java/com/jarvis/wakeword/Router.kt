package com.jarvis.wakeword

/** Decides what kind of work a request is, and which AI service should try it first. Plain Kotlin. */
object Router {

    enum class Target { FAST, ADVANCED, RESEARCH, LOCAL }

    private val COMPLEX = Regex(
        "\\b(code|coding|debug|architecture|plan|planning|analy[sz]e|analysis|compare|research|design|" +
            "implement|explain in detail|step by step|solve|calculate|why does|trade-?offs?)\\b"
    )

    @Volatile
    var last = "No request yet."

    fun target(
        message: String, quick: Boolean = false, files: Boolean = false, hardAgent: Boolean = false,
        offline: Boolean = false, live: Boolean = false
    ): Target = when {
        offline -> Target.LOCAL
        live -> Target.RESEARCH
        quick -> Target.FAST
        files || hardAgent || message.length > 600 || COMPLEX.containsMatchIn(message.lowercase()) -> Target.ADVANCED
        else -> Target.FAST
    }

    // Used until a service has been timed on this phone
    private val GUESS = mapOf("groq" to 1500L, "gemini" to 3000L, "openrouter" to 6000L, "claude" to 4000L, "openai" to 4500L)

    /** [ready] services with a key. A service the user chose by name is the only one used. */
    fun order(selected: String, target: Target, ready: Set<String>, now: Long = System.currentTimeMillis()): List<String> {
        val wanted = when {
            selected in Routing.PROVIDERS -> listOf(selected)
            target == Target.ADVANCED -> listOf("claude", "gemini", "openrouter", "openai", "groq")
            else -> listOf("groq", "gemini", "openrouter", "claude", "openai")
                .sortedBy { Health.speed(it) ?: GUESS.getValue(it) }
        }
        return Health.order(wanted.filter { it in ready }, now)
    }
}

/** Where a failure came from, so the user is told what to fix. */
object Failure {

    enum class Cause(val advice: String) {
        INTERNET("The internet connection failed. Check mobile data or Wi-Fi."),
        KEY("A service refused the request. Check your API key and model name in Settings."),
        LIMIT("The usage limit is reached. Try again in a few minutes."),
        SERVICE("The AI service is having trouble. Try again shortly."),
        APP("JARVIS could not process the reply.")
    }

    fun cause(error: Throwable): Cause {
        val text = error.message.orEmpty().lowercase()
        val kind = error.javaClass.simpleName
        return when {
            kind == "UnknownHostException" || kind == "ConnectException" || "unable to resolve" in text -> Cause.INTERNET
            "429" in text || "usage limit" in text || "rate limit" in text -> Cause.LIMIT
            Regex("(error|http) (400|401|403)\\b").containsMatchIn(text) -> Cause.KEY
            Regex("(error|http) 5\\d\\d").containsMatchIn(text) || "timed out" in text ||
                kind == "SocketTimeoutException" || "empty reply" in text -> Cause.SERVICE
            else -> Cause.APP
        }
    }

    /** The one thing most worth telling the user when every service failed. */
    fun advice(causes: List<Cause>): String = (listOf(Cause.INTERNET, Cause.LIMIT, Cause.KEY, Cause.SERVICE)
        .firstOrNull { it in causes } ?: Cause.APP).advice
}
