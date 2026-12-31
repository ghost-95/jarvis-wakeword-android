package com.jarvis.core.tools

import com.jarvis.core.runtime.withRetryAndTimeout

enum class RiskClass { LOW_READ_ONLY, MEDIUM_REVERSIBLE, HIGH_SENSITIVE }

data class ToolResult(val toolId: String, val success: Boolean, val payload: Map<String, Any?>, val verified: Boolean, val recoveryHint: String? = null)

interface JarvisTool {
    val id: String; val description: String; val inputSchemaJson: String
    val requiredPermissions: List<String>; val riskClass: RiskClass
    val timeoutMs: Long; val resultFormat: String
    suspend fun execute(args: Map<String, Any?>): Map<String, Any?>
    suspend fun verify(args: Map<String, Any?>, output: Map<String, Any?>): Boolean = true
    suspend fun recover(error: Throwable): String = "Retry later or check permissions"
}

class ToolRegistry(
    private val hasPermission: (String) -> Boolean,
    private val approveHighRisk: suspend (JarvisTool, Map<String, Any?>) -> Boolean
) {
    private val tools = mutableMapOf<String, JarvisTool>()
    fun register(tool: JarvisTool) { tools[tool.id] = tool }

    suspend fun invoke(toolId: String, args: Map<String, Any?>): ToolResult {
        val tool = tools[toolId] ?: return ToolResult(toolId, false, emptyMap(), false, "Unknown tool")
        tool.requiredPermissions.firstOrNull { !hasPermission(it) }?.let {
            return ToolResult(toolId, false, emptyMap(), false, "Missing permission: $it")
        }
        if (tool.riskClass == RiskClass.HIGH_SENSITIVE && !approveHighRisk(tool, args)) {
            return ToolResult(toolId, false, emptyMap(), false, "User denied sensitive action")
        }
        return try {
            val out = withRetryAndTimeout(tool.timeoutMs, maxRetries = 1) { tool.execute(args) }
            val ok = tool.verify(args, out)
            ToolResult(toolId, ok, out, ok, if (ok) null else "Post-execution verification failed")
        } catch (e: Throwable) {
            ToolResult(toolId, false, mapOf("error" to (e.message ?: "unknown")), false, tool.recover(e))
        }
    }
}
