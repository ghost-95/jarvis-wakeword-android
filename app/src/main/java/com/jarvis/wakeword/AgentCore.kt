package com.jarvis.wakeword

/**
 * The rules for letting the AI use tools. No Android code here, so it can be tested on its own.
 * The model only asks. This class decides what really runs.
 */
object AgentCore {

    /** READ looks something up, ACT changes something small, ASK always needs the owner's yes. */
    enum class Risk { READ, ACT, ASK }

    data class Outcome(val ok: Boolean, val text: String, val uncertain: Boolean = false)

    data class Call(val name: String, val args: Map<String, String>, val id: String = "")

    data class Turn(val calls: List<Call>, val text: String)

    class Tool(
        val name: String,
        val about: String,
        /** Name to description. A name ending in ? is optional. */
        val params: List<Pair<String, String>>,
        val risk: Risk,
        /** True when the result can contain text written by strangers, such as web pages. */
        val untrusted: Boolean = false,
        /** The exact action that would run, in words, with the exact arguments. Null if impossible. */
        val preview: (Map<String, String>) -> Pair<Map<String, String>, String>? = { args ->
            args to "$name ${args.values.joinToString(", ")}"
        },
        val run: (Map<String, String>) -> Outcome
    )

    class Pending(val tool: Tool, val args: Map<String, String>, val description: String, val asked: Long)

    class Result(val text: String, val pending: Pending?)

    private const val ROUNDS = 5
    private const val CALLS = 8

    fun run(
        tools: List<Tool>,
        model: (List<Pair<Call, Outcome>>) -> Turn,
        now: () -> Long = System::currentTimeMillis
    ): Result {
        val receipts = mutableListOf<String>()
        val done = mutableSetOf<String>()
        var results = emptyList<Pair<Call, Outcome>>()
        var tainted = false
        var count = 0

        fun finish(words: String, pending: Pending? = null): Result {
            val proof = if (receipts.isEmpty()) "" else "\n\n" + receipts.joinToString("\n")
            return Result((words.trim() + proof).trim(), pending)
        }

        repeat(ROUNDS) {
            val turn = try {
                model(results)
            } catch (e: Exception) {
                // What was already done must still be reported, so nobody repeats it
                if (receipts.isEmpty()) throw e
                return finish("I lost the connection before I could finish.")
            }
            if (turn.calls.isEmpty()) return finish(turn.text.ifBlank { "I could not work that out." })
            results = turn.calls.map { call ->
                val tool = tools.firstOrNull { it.name == call.name }
                val missing = tool?.params.orEmpty().map { it.first }
                    .filter { !it.endsWith("?") && call.args[it].isNullOrBlank() }
                val key = call.name + call.args.toSortedMap()
                val outcome = when {
                    ++count > CALLS -> Outcome(false, "Too many tool calls. Stop and answer now.")
                    tool == null -> Outcome(false, "There is no such tool.")
                    missing.isNotEmpty() -> Outcome(false, "Missing: ${missing.joinToString()}.")
                    tool.risk != Risk.READ && key in done -> Outcome(false, "Already tried in this request.")
                    // After reading strangers' text, even small changes need the owner's yes
                    tool.risk == Risk.ASK || (tool.risk == Risk.ACT && tainted) -> {
                        val exact = tool.preview(call.args)
                        if (exact == null) Outcome(false, "Nothing matches that, so nothing to do.")
                        else return finish(
                            "I need your OK first: ${exact.second}. Say yes or no.",
                            Pending(tool, exact.first, exact.second, now())
                        )
                    }
                    else -> {
                        if (tool.risk != Risk.READ) done.add(key)
                        val outcome = execute(tool, call.args)
                        if (tool.untrusted) tainted = true
                        if (tool.risk != Risk.READ) receipts.add(receipt(outcome))
                        outcome
                    }
                }
                call to outcome
            }
        }
        return finish("I stopped after several steps without finishing.")
    }

    private fun execute(tool: Tool, args: Map<String, String>): Outcome = try {
        tool.run(args)
    } catch (e: Exception) {
        if (tool.risk == Risk.READ) Outcome(false, "It failed: ${e.message}")
        else Outcome(false, "${tool.name} may or may not have happened. Check before trying again.", true)
    }

    private fun receipt(outcome: Outcome) = when {
        outcome.uncertain -> "Not confirmed: ${outcome.text}"
        outcome.ok -> "Done: ${outcome.text}"
        else -> "Not done: ${outcome.text}"
    }

    private val YES = setOf("yes", "yes do it", "do it", "approve", "approve it", "confirm", "haan", "ha", "ok do it")
    private val NO = setOf("no", "don't", "do not", "cancel", "reject", "nahi", "stop")

    /**
     * The owner's answer to a waiting action. Null means the message was not an answer.
     * The caller must drop [pending] after any message, so one yes can never be used twice.
     */
    fun answer(pending: Pending, message: String, now: Long = System.currentTimeMillis()): String? {
        val said = message.lowercase().trim().trimEnd('.', '!')
        return when {
            said in NO -> "All right, I did not do it."
            said !in YES -> null
            now - pending.asked > 60_000 -> "That request timed out, so nothing was done. Please ask again."
            else -> receipt(execute(pending.tool, pending.args))
        }
    }
}
