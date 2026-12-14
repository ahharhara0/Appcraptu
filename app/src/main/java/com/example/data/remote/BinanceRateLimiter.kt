package com.example.data.remote

import kotlinx.coroutines.delay
import retrofit2.HttpException
import kotlin.math.min

class RateLimitException(
    val statusCode: Int,
    val retryAfterSeconds: Long? = null,
    message: String = "HTTP $statusCode Rate Limited"
) : RuntimeException(message)

/**
 * Binance Futures REST rate limiter honoring X-MBX-USED-WEIGHT-1M response headers
 * and applying exponential backoff on HTTP 429 / 418 responses.
 */
class BinanceRateLimiter(
    private val softWeightLimit1m: Int = 1800,
    private val baseBackoffMs: Long = 1_000L,
    private val maxBackoffMs: Long = 32_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {
    @Volatile
    var observedUsedWeight1m: Int = 0
        private set

    @Volatile
    var backoffUntilMs: Long = 0L
        private set

    @Volatile
    var backoffCount: Int = 0
        private set

    @Volatile
    var weightThrottleCount: Int = 0
        private set

    private var currentMinuteBucket: Long = -1L

    @Synchronized
    fun observeHeaders(usedWeightHeader: String?, retryAfterHeader: String? = null) {
        val now = clock()
        val bucket = now / 60_000L
        if (bucket != currentMinuteBucket) {
            currentMinuteBucket = bucket
            observedUsedWeight1m = 0
        }
        usedWeightHeader?.trim()?.toIntOrNull()?.let { weight ->
            observedUsedWeight1m = weight.coerceAtLeast(0)
        }
        retryAfterHeader?.trim()?.toLongOrNull()?.let { sec ->
            if (sec > 0L) {
                backoffUntilMs = maxOf(backoffUntilMs, now + sec * 1_000L)
            }
        }
    }

    @Synchronized
    fun recordExpectedWeight(estimatedWeight: Int) {
        val now = clock()
        val bucket = now / 60_000L
        if (bucket != currentMinuteBucket) {
            currentMinuteBucket = bucket
            observedUsedWeight1m = 0
        }
        observedUsedWeight1m += estimatedWeight.coerceAtLeast(1)
    }

    suspend fun <T> execute(
        estimatedWeight: Int = 1,
        maxRetries: Int = 3,
        block: suspend () -> T
    ): T {
        var attempt = 0
        while (true) {
            awaitPermit(estimatedWeight)
            try {
                val result = block()
                recordExpectedWeight(estimatedWeight)
                return result
            } catch (e: HttpException) {
                val headers = e.response()?.headers()
                observeHeaders(
                    usedWeightHeader = headers?.get("X-MBX-USED-WEIGHT-1M")
                        ?: headers?.get("X-MBX-USED-WEIGHT"),
                    retryAfterHeader = headers?.get("Retry-After")
                )
                val code = e.code()
                if ((code == 429 || code == 418) && attempt < maxRetries) {
                    val retrySec = headers?.get("Retry-After")?.toLongOrNull()
                    applyBackoff(attempt, retrySec)
                    attempt++
                    continue
                }
                throw e
            } catch (e: RateLimitException) {
                if ((e.statusCode == 429 || e.statusCode == 418) && attempt < maxRetries) {
                    applyBackoff(attempt, e.retryAfterSeconds)
                    attempt++
                    continue
                }
                throw e
            }
        }
    }

    private suspend fun awaitPermit(estimatedWeight: Int) {
        val now = clock()
        val bucket = now / 60_000L
        synchronized(this) {
            if (bucket != currentMinuteBucket) {
                currentMinuteBucket = bucket
                observedUsedWeight1m = 0
            }
        }

        val waitBackoff = backoffUntilMs - now
        if (waitBackoff > 0L) {
            sleeper(waitBackoff)
        }

        val currentNow = clock()
        val currentWeight = observedUsedWeight1m
        if (currentWeight + estimatedWeight >= softWeightLimit1m) {
            val nextMinuteStart = ((currentNow / 60_000L) + 1L) * 60_000L
            val waitMs = (nextMinuteStart - currentNow).coerceIn(250L, 60_000L)
            synchronized(this) {
                weightThrottleCount++
                observedUsedWeight1m = 0
                currentMinuteBucket = (currentNow + waitMs) / 60_000L
            }
            sleeper(waitMs)
        }
    }

    private suspend fun applyBackoff(attempt: Int, retryAfterSeconds: Long?) {
        val expMs = baseBackoffMs * (1L shl attempt.coerceAtMost(5))
        val headerMs = (retryAfterSeconds ?: 0L) * 1_000L
        val delayMs = min(maxBackoffMs, maxOf(expMs, headerMs)).coerceAtLeast(baseBackoffMs)
        val now = clock()
        synchronized(this) {
            backoffCount++
            backoffUntilMs = maxOf(backoffUntilMs, now + delayMs)
        }
        sleeper(delayMs)
    }

    companion object {
        val shared = BinanceRateLimiter()
    }
}
