package com.jarvis.tools

enum class RiskClass { READ_ONLY, LOW, MEDIUM, HIGH }

data class ToolSpec(
    val id: String, val description: String, val inputSchema: String,
    val permissions: List<String>, val risk: RiskClass,
    val timeoutMs: Long = 15_000, val resultFormat: String = "text"
)

data class ToolResult(val ok: Boolean, val output: String, val error: String? = null, val verified: Boolean = false)

interface Tool {
    val spec: ToolSpec
    suspend fun execute(input: Map<String, Any?>): ToolResult
    suspend fun verify(input: Map<String, Any?>, result: ToolResult): Boolean = result.ok
    suspend fun recover(input: Map<String, Any?>, error: Throwable): ToolResult? = null
}
