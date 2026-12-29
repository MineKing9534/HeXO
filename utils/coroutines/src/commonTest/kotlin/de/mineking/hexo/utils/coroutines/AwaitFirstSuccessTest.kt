package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AwaitFirstSuccessTest {
    private data object RequestError : IError

    @Test
    fun `input-order strategy prefers the first successful request`() = runTest {
        val started = mutableListOf<Int>()
        val result = awaitFirstSuccess(
            {
                started += 1
                delay(3)
                Result.Success("left")
            },
            {
                started += 2
                delay(1)
                Result.Success("middle")
            },
            {
                started += 3
                delay(1)
                Result.Success("right")
            },
            strategy = FirstSuccessStrategy.INPUT_ORDER,
        )

        assertEquals(Result.Success("left"), result)
        assertEquals(setOf(1, 2, 3), started.toSet())
    }

    @Test
    fun `input-order strategy falls back to the earliest success`() = runTest {
        val result = awaitFirstSuccess(
            {
                delay(3)
                Result.Error(RequestError)
            },
            {
                delay(1)
                Result.Success("middle")
            },
            {
                delay(1)
                Result.Success("right")
            },
            strategy = FirstSuccessStrategy.INPUT_ORDER,
        )

        assertEquals(Result.Success("middle"), result)
    }

    @Test
    fun `input-order strategy accepts a collection of operations`() = runTest {
        val operations: List<suspend () -> Result<String, RequestError>> = listOf(
            { Result.Error(RequestError) },
            { Result.Success("right") },
        )

        assertEquals(
            Result.Success("right"),
            awaitFirstSuccess(operations, FirstSuccessStrategy.INPUT_ORDER),
        )
    }

    @Test
    fun `race strategy returns the first successful completion`() = runTest {
        val result = awaitFirstSuccess(
            {
                delay(3)
                Result.Success("left")
            },
            {
                delay(1)
                Result.Success("right")
            },
        )

        assertEquals(Result.Success("right"), result)
    }

    @Test
    fun `race strategy returns a successful request after an error`() = runTest {
        val result = awaitFirstSuccess(
            { Result.Error(RequestError) },
            {
                delay(1)
                Result.Success("success")
            },
        )

        assertEquals(Result.Success("success"), result)
    }

    @Test
    fun `race strategy survives a thrown request`() = runTest {
        val result = awaitFirstSuccess(
            { throw IllegalStateException("request failed") },
            {
                delay(1)
                Result.Success("success")
            },
        )

        assertEquals(Result.Success("success"), result)
    }

    @Test
    fun `await both or one preserves the successful request`() = runTest {
        val (first, second) = awaitBothOrOne(
            { throw IllegalStateException("request failed") },
            {
                delay(1)
                "success"
            },
        )

        assertEquals(null, first)
        assertEquals("success", second)
    }

    @Test
    fun `await both with failures retains partial failure information`() = runTest {
        val result = awaitBothWithFailures(
            { throw IllegalStateException("request failed") },
            {
                delay(1)
                "success"
            },
        )

        assertEquals(null, result.first)
        assertEquals("success", result.second)
        assertEquals("request failed", result.failures.single().message)
    }

    @Test
    fun `await both or one treats a request cancellation as a failure`() = runTest {
        val (first, second) = awaitBothOrOne(
            { throw CancellationException("request cancelled") },
            {
                delay(1)
                "success"
            },
        )

        assertEquals(null, first)
        assertEquals("success", second)
    }

    @Test
    fun `await both or one returns both successful requests`() = runTest {
        val result = awaitBothOrOne({ "first" }, { "second" })

        assertEquals("first" to "second", result)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `caller cancellation still cancels requests`() = runTest {
        val request = launch {
            val result = awaitBothOrOne(
                { awaitCancellation() },
                { awaitCancellation() },
            )
            error("Cancelled requests unexpectedly returned $result")
        }
        runCurrent()

        request.cancel()
        request.join()

        assertTrue(request.isCancelled)
    }

    @Test
    fun `await both or one rethrows when both requests fail`() = runTest {
        val exception = assertFailsWith<IllegalStateException> {
            awaitBothOrOne(
                { throw IllegalStateException("first failed") },
                { throw IllegalStateException("second failed") },
            )
        }

        assertEquals("second failed", exception.message)
    }
}
