package com.musicplayer.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RetryingFlowTest {

    @Test
    fun `collectWithRetry restarts upstream after transient failure`() = runTest {
        var attempts = 0
        val emitted = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()

        flow {
            attempts += 1
            if (attempts == 1) throw IOException("transient")
            emit(1)
            emit(2)
        }.collectWithRetry(
            retryDelayMs = 10L,
            onError = { errors += it },
        ) { emitted += it }

        assertEquals(2, attempts)
        assertEquals(listOf(1, 2), emitted)
        assertEquals(1, errors.size)
    }

    @Test
    fun `collectLatestWithRetry restarts upstream after transient failure`() = runTest {
        var attempts = 0
        val emitted = mutableListOf<Int>()

        flow {
            attempts += 1
            if (attempts == 1) throw IOException("transient")
            emit(1)
            emit(2)
        }.collectLatestWithRetry(retryDelayMs = 10L) { emitted += it }

        assertEquals(2, attempts)
        assertEquals(listOf(1, 2), emitted)
    }

    @Test
    fun `collector exception is reported without resubscribing upstream`() = runTest {
        var upstreamStarts = 0
        val received = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()

        flow {
            upstreamStarts += 1
            emit(1)
            emit(2)
        }.collectWithRetry(
            retryDelayMs = 10L,
            onError = { errors += it },
        ) { value ->
            if (value == 1) throw IllegalStateException("collector failure")
            received += value
        }

        assertEquals(1, upstreamStarts)
        assertEquals(listOf(2), received)
        assertEquals(1, errors.size)
    }

    @Test
    fun `cancellation is rethrown without retrying`() = runTest {
        var attempts = 0
        val result = runCatching {
            flow<Int> {
                attempts += 1
                throw CancellationException("cancelled")
            }.collectWithRetry(retryDelayMs = 10L) { }
        }

        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(1, attempts)
    }
}
