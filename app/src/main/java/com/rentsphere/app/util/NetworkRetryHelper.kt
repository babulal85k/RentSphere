package com.rentsphere.app.util

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Bounded exponential-backoff retry utility for idempotent / read / transient-network
 * operations. Never retries permission denials, validation errors, or failed preconditions.
 */
object NetworkRetryHelper {

    fun isRetryable(throwable: Throwable): Boolean {
        return when (throwable) {
            is FirebaseNetworkException,
            is SocketTimeoutException,
            is IOException -> true
            is FirebaseFunctionsException -> throwable.code in setOf(
                FirebaseFunctionsException.Code.UNAVAILABLE,
                FirebaseFunctionsException.Code.DEADLINE_EXCEEDED,
                FirebaseFunctionsException.Code.ABORTED,
                FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED
            )
            is FirebaseFirestoreException -> throwable.code in setOf(
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                FirebaseFirestoreException.Code.ABORTED
            )
            else -> false
        }
    }

    suspend fun <T> executeWithRetry(
        maxAttempts: Int = 3,
        initialDelayMs: Long = 350L,
        maxDelayMs: Long = 3_000L,
        backoffMultiplier: Double = 2.0,
        block: suspend (attempt: Int) -> T
    ): T {
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
        var currentDelay = initialDelayMs.coerceAtLeast(0L)
        var lastError: Throwable? = null

        for (attempt in 1..maxAttempts) {
            try {
                return block(attempt)
            } catch (err: Throwable) {
                lastError = err
                if (attempt >= maxAttempts || !isRetryable(err)) {
                    throw err
                }
                if (currentDelay > 0L) {
                    delay(currentDelay)
                }
                currentDelay = (currentDelay * backoffMultiplier).toLong().coerceAtMost(maxDelayMs)
            }
        }
        throw lastError ?: IllegalStateException("Retry loop exited unexpectedly")
    }
}
