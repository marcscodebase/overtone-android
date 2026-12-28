package com.musicplayer.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.retryWhen

internal const val DEFAULT_OBSERVER_RETRY_DELAY_MS = 1_000L

/**
 * Collects a [Flow], restarting only the upstream collection after a transient failure and
 * pausing [retryDelayMs] between attempts. Exceptions thrown by [collector] are reported to
 * [onError] without re-subscribing to upstream or replaying previous emissions. Cancellation is
 * always propagated immediately.
 */
internal suspend fun <T> Flow<T>.collectWithRetry(
    retryDelayMs: Long = DEFAULT_OBSERVER_RETRY_DELAY_MS,
    onError: (Throwable) -> Unit = {},
    collector: suspend (T) -> Unit,
) {
    retryWhen { cause, _ ->
        if (cause is CancellationException) {
            false
        } else {
            onError(cause)
            delay(retryDelayMs.coerceAtLeast(0L))
            true
        }
    }.collect { value ->
        try {
            collector(value)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            onError(t)
        }
    }
}

/**
 * Same as [collectWithRetry], but applies [collectLatest] semantics so a new upstream emission
 * cancels the previous [collector] invocation.
 */
internal suspend fun <T> Flow<T>.collectLatestWithRetry(
    retryDelayMs: Long = DEFAULT_OBSERVER_RETRY_DELAY_MS,
    onError: (Throwable) -> Unit = {},
    collector: suspend (T) -> Unit,
) {
    retryWhen { cause, _ ->
        if (cause is CancellationException) {
            false
        } else {
            onError(cause)
            delay(retryDelayMs.coerceAtLeast(0L))
            true
        }
    }.collectLatest { value ->
        try {
            collector(value)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            onError(t)
        }
    }
}
