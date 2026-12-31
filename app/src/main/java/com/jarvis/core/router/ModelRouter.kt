package com.jarvis.core.router

import com.jarvis.core.offline.NetworkMode
import com.jarvis.core.runtime.ProviderHealthMonitor
import com.jarvis.core.runtime.withRetryAndTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

enum class ModelTier { FAST_CLOUD, ADVANCED_CLOUD, RESEARCH_ENGINE, LOCAL_ENGINE }
enum class RequestIntent { QUICK_COMMAND, CONVERSATION, CODING_OR_REASONING, LIVE_RESEARCH, MISSION, OFFLINE_LOCAL }

data class RoutingRequest(
    val prompt: String,
    val intent: RequestIntent? = null,
    val difficultyScore: Float = -1f,
    val maxLatencyMs: Long = 8000L,
    val maxCostTier: Int = 3,
    val networkMode: NetworkMode = NetworkMode.ONLINE
)

data class RouteDecision(
    val primaryTier: ModelTier,
    val fallbackChain: List<ModelTier>,
    val detectedIntent: RequestIntent,
    val reason: String
)

interface ModelProvider {
    val id: String
    val tier: ModelTier
    val costTier: Int
    val isAvailable: Boolean
    fun stream(prompt: String): Flow<String>
}

class ModelRouter(private val providers: List<ModelProvider>, private val health: ProviderHealthMonitor) {
    private val liveKeywords = listOf("score", "live", "today", "price", "stock", "weather", "aqi", "news", "latest", "match")
    private val reasoningKeywords = listOf("architect", "debug", "refactor", "prove", "analyze", "compare", "write code", "kotlin", "python")

    fun classifyIntent(prompt: String): Pair<RequestIntent, Float> {
        val lower = prompt.lowercase()
        return when {
            lower.startsWith("turn on") || lower.startsWith("open ") || lower.length < 22 -> RequestIntent.QUICK_COMMAND to 0.1f
            liveKeywords.any { lower.contains(it) } -> RequestIntent.LIVE_RESEARCH to 0.7f
            lower.contains("report") && lower.contains("pdf") -> RequestIntent.MISSION to 0.9f
            reasoningKeywords.any { lower.contains(it) } || prompt.length > 260 -> RequestIntent.CODING_OR_REASONING to 0.85f
            else -> RequestIntent.CONVERSATION to 0.4f
        }
    }

    fun decide(req: RoutingRequest): RouteDecision {
        val (autoIntent, autoDiff) = classifyIntent(req.prompt)
        val intent = req.intent ?: autoIntent
        val diff = if (req.difficultyScore >= 0f) req.difficultyScore else autoDiff
        if (req.networkMode == NetworkMode.OFFLINE || req.maxCostTier == 0) {
            return RouteDecision(ModelTier.LOCAL_ENGINE, listOf(ModelTier.LOCAL_ENGINE), RequestIntent.OFFLINE_LOCAL, "Offline/zero-cost")
        }
        val primary = when (intent) {
            RequestIntent.QUICK_COMMAND -> ModelTier.FAST_CLOUD
            RequestIntent.LIVE_RESEARCH -> ModelTier.RESEARCH_ENGINE
            RequestIntent.MISSION, RequestIntent.CODING_OR_REASONING ->
                if (diff >= 0.65f && req.maxCostTier >= 2) ModelTier.ADVANCED_CLOUD else ModelTier.FAST_CLOUD
            RequestIntent.CONVERSATION ->
                if (diff >= 0.75f && req.maxCostTier >= 2) ModelTier.ADVANCED_CLOUD else ModelTier.FAST_CLOUD
            RequestIntent.OFFLINE_LOCAL -> ModelTier.LOCAL_ENGINE
        }
        val fallbacks = when (primary) {
            ModelTier.ADVANCED_CLOUD -> listOf(ModelTier.FAST_CLOUD, ModelTier.LOCAL_ENGINE)
            ModelTier.RESEARCH_ENGINE -> listOf(ModelTier.ADVANCED_CLOUD, ModelTier.FAST_CLOUD, ModelTier.LOCAL_ENGINE)
            ModelTier.FAST_CLOUD -> listOf(ModelTier.ADVANCED_CLOUD, ModelTier.LOCAL_ENGINE)
            ModelTier.LOCAL_ENGINE -> listOf(ModelTier.FAST_CLOUD)
        }
        return RouteDecision(primary, fallbacks, intent, "intent=$intent diff=$diff")
    }

    fun streamWithFallback(req: RoutingRequest): Flow<String> = flow {
        val decision = decide(req)
        val tiers = listOf(decision.primaryTier) + decision.fallbackChain
        var lastError: Throwable? = null
        for (tier in tiers) {
            val provider = providers
                .filter { it.tier == tier && it.isAvailable && it.costTier <= req.maxCostTier && health.isHealthy(it.id) }
                .minByOrNull { health.averageLatencyMs(it.id) } ?: continue
            val start = System.currentTimeMillis()
            try {
                withRetryAndTimeout(req.maxLatencyMs, maxRetries = 1, breaker = health.breaker(provider.id)) {
                    provider.stream(req.prompt).collect { emit(it) }
                }
                health.recordLatency(provider.id, System.currentTimeMillis() - start)
                return@flow
            } catch (e: Throwable) {
                lastError = e
                health.breaker(provider.id).recordFailure()
            }
        }
        throw lastError ?: IllegalStateException("All model providers failed")
    }
}
