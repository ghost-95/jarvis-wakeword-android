package com.jarvis.core.runtime

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

object JarvisDispatchers {
    val aiPool = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "jarvis-ai-worker").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    val searchPool = Executors.newFixedThreadPool(6) { r ->
        Thread(r, "jarvis-search-worker").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    val ioPool = Dispatchers.IO.limitedParallelism(8)
    val voicePool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-voice-rt").apply { priority = Thread.MAX_PRIORITY; isDaemon = true }
    }.asCoroutineDispatcher()

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

enum class CircuitState { CLOSED, OPEN, HALF_OPEN }

class CircuitBreaker(
    val name: String,
    private val failureThreshold: Int = 3,
    private val openDurationMs: Long = 30_000L,
    private val halfOpenSuccessThreshold: Int = 1
) {
    private val failureCount = AtomicInteger(0)
    private val halfOpenSuccesses = AtomicInteger(0)
    private val openedAtMs = AtomicLong(0L)

    @Volatile var state: CircuitState = CircuitState.CLOSED
        private set

    fun allowRequest(): Boolean = when (state) {
        CircuitState.CLOSED -> true
        CircuitState.OPEN -> {
            if (System.currentTimeMillis() - openedAtMs.get() >= openDurationMs) {
                state = CircuitState.HALF_OPEN
                halfOpenSuccesses.set(0)
                true
            } else false
        }
        CircuitState.HALF_OPEN -> true
    }

    fun recordSuccess() {
        failureCount.set(0)
        if (state == CircuitState.HALF_OPEN && halfOpenSuccesses.incrementAndGet() >= halfOpenSuccessThreshold) {
            state = CircuitState.CLOSED
        }
    }

    fun recordFailure() {
        val count = failureCount.incrementAndGet()
        if (state == CircuitState.HALF_OPEN || count >= failureThreshold) {
            state = CircuitState.OPEN
            openedAtMs.set(System.currentTimeMillis())
        }
    }
}

class ProviderHealthMonitor {
    private val breakers = ConcurrentHashMap<String, CircuitBreaker>()
    private val latencies = ConcurrentHashMap<String, AtomicLong>()

    fun breaker(providerId: String): CircuitBreaker =
        breakers.getOrPut(providerId) { CircuitBreaker(providerId) }

    fun recordLatency(providerId: String, ms: Long) {
        latencies.computeIfAbsent(providerId) { AtomicLong(ms) }.set(ms)
    }

    fun averageLatencyMs(providerId: String): Long = latencies[providerId]?.get() ?: 500L
    fun isHealthy(providerId: String): Boolean = breaker(providerId).allowRequest()
}

suspend fun <T> withRetryAndTimeout(
    timeoutMs: Long,
    maxRetries: Int = 2,
    baseDelayMs: Long = 250L,
    breaker: CircuitBreaker? = null,
    block: suspend () -> T
): T {
    if (breaker != null && !breaker.allowRequest()) {
        throw IllegalStateException("Circuit breaker OPEN for ${breaker.name}")
    }
    var lastError: Throwable? = null
    for (attempt in 0..maxRetries) {
        try {
            val result = withTimeout(timeoutMs) { block() }
            breaker?.recordSuccess()
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastError = e
            breaker?.recordFailure()
            if (attempt < maxRetries) {
                val backoff = min(4000L, (baseDelayMs * 2.0.pow(attempt)).toLong())
                delay(backoff + Random.nextLong(0, 120))
            }
        }
    }
    throw lastError ?: RuntimeException("Operation failed after retries")
}

enum class DataVolatility { STATIC, SLOW, LIVE_NEVER_CACHE }

class SafeCache<K, V> {
    private data class Entry<V>(val value: V, val expiresAtMs: Long, val volatility: DataVolatility)
    private val map = ConcurrentHashMap<K, Entry<V>>()

    fun put(key: K, value: V, ttlMs: Long, volatility: DataVolatility) {
        if (volatility == DataVolatility.LIVE_NEVER_CACHE) return
        map[key] = Entry(value, System.currentTimeMillis() + ttlMs, volatility)
    }

    fun get(key: K): V? {
        val entry = map[key] ?: return null
        if (entry.volatility == DataVolatility.LIVE_NEVER_CACHE || System.currentTimeMillis() > entry.expiresAtMs) {
            map.remove(key)
            return null
        }
        return entry.value
    }
}

fun Flow<String>.chunkForStreamingTts(firstClauseMaxChars: Int = 45): Flow<String> = flow {
    val buffer = StringBuilder()
    var emittedFirst = false
    val sentenceEnd = Regex("[.!?\\n]+\\s*")
    val clauseEnd = Regex("""[,;:]\s+""")
    collect { chunk ->
        buffer.append(chunk)
        while (true) {
            val text = buffer.toString()
            if (!emittedFirst && text.length >= 16) {
                val match = clauseEnd.find(text) ?: sentenceEnd.find(text)
                if (match != null && match.range.last <= firstClauseMaxChars + 20) {
                    val out = text.substring(0, match.range.last + 1).trim()
                    if (out.isNotEmpty()) emit(out)
                    buffer.delete(0, match.range.last + 1)
                    emittedFirst = true
                    continue
                }
            }
            val sMatch = sentenceEnd.find(text)
            if (sMatch != null) {
                val out = text.substring(0, sMatch.range.last + 1).trim()
                if (out.isNotEmpty()) emit(out)
                buffer.delete(0, sMatch.range.last + 1)
                emittedFirst = true
            } else break
        }
    }
    val tail = buffer.toString().trim()
    if (tail.isNotEmpty()) emit(tail)
}
