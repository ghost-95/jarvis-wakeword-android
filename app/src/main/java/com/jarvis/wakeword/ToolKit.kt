package com.jarvis.wakeword

import android.content.Context
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One place where tools are declared and run. A new tool is added to this list only;
 * the Brain does not change.
 */
object ToolKit {

    private class Tool(
        val spec: ToolRules.Spec,
        val run: (Context, String) -> String,
        /** True when the result really is what the tool promised. */
        val verify: (String) -> Boolean = { it.isNotBlank() },
        val recovery: String = "Try again in a moment."
    )

    private val tools = listOf(
        Tool(ToolRules.Spec("live.price", "Market price", "gold, silver, crude oil, nifty, sensex or dollar",
            "internet", ToolRules.Risk.LOW, 20),
            { context, input -> LiveData.answer(context, "$input price").orEmpty() },
            recovery = "Check the name and the internet connection."),
        Tool(ToolRules.Spec("device.selftest", "Check every service", "none", "internet", ToolRules.Risk.LOW, 45),
            { context, _ -> SelfTest.run(context) }),
        Tool(ToolRules.Spec("memory.find", "Saved memories that fit", "words", "none", ToolRules.Risk.LOW, 10),
            { context, input ->
                Memory.get(context).fit(context, input).joinToString("\n") { "• $it" }.ifEmpty { "Nothing fits." }
            }),
        Tool(ToolRules.Spec("search.sources", "Pages behind the last search", "none", "none", ToolRules.Risk.LOW, 5),
            { context, _ -> ResearchLog.sources(context) }),
        Tool(ToolRules.Spec("search.history", "Past searches", "none", "none", ToolRules.Risk.LOW, 5),
            { context, _ -> ResearchLog.history(context) })
    )

    private fun run(context: Context, tool: Tool, input: String): String {
        val task = FutureTask { tool.run(context, input) }
        Thread(task, "tool-${tool.spec.id}").apply { isDaemon = true }.start()
        return try {
            val result = task.get(tool.spec.timeoutSeconds.toLong(), TimeUnit.SECONDS)
            if (tool.verify(result)) result else "${tool.spec.id} gave no result. ${tool.recovery}"
        } catch (e: TimeoutException) {
            task.cancel(true)
            "${tool.spec.id} took too long. ${tool.recovery}"
        } catch (e: Exception) {
            "${tool.spec.id} failed: ${e.cause?.message ?: e.message}. ${tool.recovery}"
        }
    }

    fun handle(context: Context, message: String): String? {
        LiveData.answer(context, message)?.let { return it }
        val said = message.trim().trimEnd('.', '!', '?')
        when (said.lowercase()) {
            "sources", "show sources", "show the sources" -> return ResearchLog.sources(context)
            "research history", "search history" -> return ResearchLog.history(context)
            "list tools", "show tools" -> return tools.joinToString("\n") {
                "• ${it.spec.id}: ${it.spec.description} (input: ${it.spec.input}; needs: ${it.spec.permission}; " +
                    "risk: ${it.spec.risk.name.lowercase()})"
            } + "\nSay: run tool live.price gold"
        }
        val call = Regex("^(approve|run) tool (\\S+)(?: (.+))?$", RegexOption.IGNORE_CASE).find(said) ?: return null
        val tool = tools.firstOrNull { it.spec.id == call.groupValues[2].lowercase() }
            ?: return "No tool has that name. Say: list tools."
        val input = call.groupValues[3]
        val approval = call.groupValues[1].equals("approve", ignoreCase = true)
        if (!ToolRules.allowed(tool.spec, input, approval, System.currentTimeMillis()))
            return "That is a high risk action. To allow it, say: approve tool ${tool.spec.id} $input"
        return run(context, tool, input)
    }
}
