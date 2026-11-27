package com.cloudvault.app.util

import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.pow

object BackoffPolicy {

    fun computeDelayMs(
        attempt: Int,
        baseDelayMs: Long = 1_500L,
        maxDelayMs: Long = 60_000L,
        errorMessage: String? = null,
    ): Long {
        val floodWaitSec = extractFloodWaitSeconds(errorMessage)
        if (floodWaitSec != null && floodWaitSec > 0L) {
            return (floodWaitSec + 1L) * 1_000L
        }
        val exp = baseDelayMs * 2.0.pow(attempt.coerceIn(0, 10)).toLong()
        return min(exp, maxDelayMs)
    }

    fun extractFloodWaitSeconds(errorMessage: String?): Long? {
        if (errorMessage.isNullOrBlank()) return null
        val match = Regex("FLOOD_WAIT_(\\d+)", RegexOption.IGNORE_CASE).find(errorMessage)
            ?: Regex("retry after (\\d+)", RegexOption.IGNORE_CASE).find(errorMessage)
        return match?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    suspend fun <T> retryWithBackoff(
        maxAttempts: Int = 3,
        baseDelayMs: Long = 1_500L,
        throttleBetweenCallsMs: Long = 350L,
        block: suspend (attempt: Int) -> T,
    ): T {
        var lastError: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            if (throttleBetweenCallsMs > 0L && attempt == 0) {
                delay(throttleBetweenCallsMs)
            }
            try {
                return block(attempt)
            } catch (t: Throwable) {
                lastError = t
                if (attempt == maxAttempts - 1) break
                val delayMs = computeDelayMs(
                    attempt = attempt,
                    baseDelayMs = baseDelayMs,
                    errorMessage = t.message,
                )
                delay(delayMs)
            }
        }
        throw lastError ?: IllegalStateException("Retry failed without exception")
    }
}

