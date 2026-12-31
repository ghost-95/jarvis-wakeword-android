package com.jarvis.tools

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ToolRegistry(
    private val approve: suspend (ToolSpec, Map<String, Any?>) -> Boolean,
    private val scope: CoroutineScope
) {
    private val tools = mutableMapOf<String, Tool>()
    private val gate = Semaphore(4)

    fun register(tool: Tool) { tools[tool.spec.id] = tool }
    fun get(id: String): Tool? = tools[id]
    fun list(): List<ToolSpec> = tools.values.map { it.spec }

    suspend fun run(id: String, input: Map<String, Any?>): ToolResult {
        val tool = tools[id] ?: return ToolResult(false, "", "Unknown tool: $id")
        if (tool.spec.risk == RiskClass.HIGH || tool.spec.risk == RiskClass.MEDIUM) {
            if (!approve(tool.spec, input)) return ToolResult(false, "", "Approval denied for $id")
        }
        return gate.withPermit {
            withTimeoutOrNull(tool.spec.timeoutMs) {
                val first = runCatching { tool.execute(input) }.getOrElse { e ->
                    tool.recover(input, e) ?: ToolResult(false, "", "Tool $id failed: ${e.message}")
                }
                if (first.ok) first.copy(verified = runCatching { tool.verify(input, first) }.getOrDefault(false))
                else first
            } ?: ToolResult(false, "", "Tool $id timed out after ${tool.spec.timeoutMs} ms")
        }
    }
}
