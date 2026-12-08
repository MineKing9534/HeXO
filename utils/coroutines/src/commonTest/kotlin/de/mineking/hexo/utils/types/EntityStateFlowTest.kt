package de.mineking.hexo.utils.types

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EntityStateFlowTest {
    @Test
    fun `load value returns failed state with default handler`() = runTest {
        val cause = IllegalStateException("load failed")
        val state = loadValue { throw cause }
        assertSame(cause, assertIs<EntityState.Failed>(state).exception)
    }

    @Test
    fun `load result returns failed state with default handler`() = runTest {
        val cause = IllegalStateException("load failed")
        val state = loadResult<Nothing, Nothing> { throw cause }
        assertSame(cause, assertIs<EntityState.Failed>(state).exception)
    }

    @Test
    fun `mutable state loader uses default failure handler`() = runTest {
        val cause = IllegalStateException("load failed")
        val state = MutableStateFlow<EntityState<String, Nothing>>(EntityState.Loading)
        state.loadResult { throw cause }
        assertSame(cause, assertIs<EntityState.Failed>(state.value).exception)
    }

    @Test
    fun `custom failure handler receives the exception once`() = runTest {
        val cause = IllegalStateException("load failed")
        val failures = mutableListOf<Throwable>()
        val state = loadValue(onFailure = { failures += it }) { throw cause }
        assertIs<EntityState.Failed>(state)
        assertEquals(listOf<Throwable>(cause), failures)
    }

    @Test
    fun `caller cancellation does not invoke failure handler`() = runTest {
        var failureReported = false
        val request = launch {
            val state = loadValue(onFailure = { failureReported = true }) {
                currentCoroutineContext().cancel()
                throw CancellationException("caller cancelled")
            }
            error("Cancelled load unexpectedly returned $state")
        }
        request.join()
        assertTrue(request.isCancelled)
        assertEquals(false, failureReported)
    }
}
