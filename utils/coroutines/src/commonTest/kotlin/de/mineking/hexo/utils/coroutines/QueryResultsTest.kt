package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.SelectorFilter
import de.mineking.hexo.utils.types.filter
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class QueryResultsTest {
    private fun query(
        entries: Flow<Int> = listOf(1, 2).asFlow(),
        count: Int = 2,
        errors: List<Throwable> = emptyList(),
    ): QueryResult<Int> = object : QueryResult<Int>, Flow<Int> by entries {
        override val totalCount = count
        override val errors = errors
    }

    @Test
    fun `merges in natural order and paginates globally while retaining full counts`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(
            Selector.offset(1).limit(2),
            { adjusted ->
                assertEquals(Selector.limit(3), adjusted)
                query()
            },
            { adjusted ->
                assertEquals(Selector.limit(3), adjusted)
                query(listOf(3, 4).asFlow(), count = 10)
            },
        )
        assertEquals(listOf(2, 3), result.toList())
        assertEquals(12, result.totalCount)
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun `retains eager failures and successful entries`() = runTest {
        val error = IllegalStateException("unavailable")
        val result = mergeQueryResults<Int, Nothing>(Selector, { throw error }, { query() })
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(2, result.totalCount)
        assertEquals(listOf(error), result.errors)
    }

    @Test
    fun `rethrows when both requests fail`() = runTest {
        val error = IllegalStateException("second")
        assertSame(error, assertFailsWith<IllegalStateException> {
            mergeQueryResults<Int, Nothing>(Selector, { throw IllegalStateException("first") }, { throw error })
        })
    }

    @Test
    fun `keeps emitted prefix and records lazy errors through nested merges`() = runTest {
        val error = IllegalStateException("next page failed")
        val inheritedError = IllegalArgumentException("nested request")
        val child = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                query(flow {
                    emit(1)
                    throw error
                })
            },
            { query(listOf(2).asFlow(), errors = listOf(inheritedError)) },
        )
        val parent = mergeQueryResults<Int, Nothing>(Selector, { child }, { query(listOf(3).asFlow()) })
        assertEquals(listOf(1, 2, 3), parent.toList())
        assertEquals(setOf(error, inheritedError), parent.errors.toSet())
        assertEquals(listOf(1, 2, 3), parent.toList())
        assertEquals(2, parent.errors.size)
    }

    @Test
    fun `source cancellation during collection allows other source to complete`() = runTest {
        val error = CancellationException("source timed out")
        val result = mergeQueryResults<Int, Nothing>(Selector, { query(flow { throw error }) }, { query() })
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(listOf(error), result.errors)
    }

    @Test
    fun `self cancelled source does not abort healthy source`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                query(flow {
                    currentCoroutineContext().cancel()
                    awaitCancellation()
                })
            },
            { query() },
        )
        assertEquals(listOf(1, 2), result.toList())
        assertTrue(result.errors.single() is CancellationException)
    }

    @Test
    fun `self cancelled eager request does not abort healthy source`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                currentCoroutineContext().cancel()
                awaitCancellation()
            },
            { query() },
        )
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(2, result.totalCount)
        assertTrue(result.errors.single() is CancellationException)
    }

    @Test
    fun `early termination does not record cancellation as a source error`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(Selector.limit(1), { query() }, { query() })
        assertEquals(listOf(1), result.toList())
        assertEquals(1, result.first())
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun `downstream errors are not swallowed`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(Selector, { query() }, { query() })
        assertFailsWith<IllegalStateException> {
            result.collect { error("consumer failed") }
        }
        assertTrue(result.errors.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `caller cancellation stops source collection`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(Selector, { query(flow { awaitCancellation() }) }, { query() })
        val job = launch { result.toList() }
        runCurrent()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(result.errors.isEmpty())
    }

    private data class TestFilter(val enabled: Boolean) : SelectorFilter<Int>

    @Test
    fun `preserves filters and leaves unbounded sources unlimited`() = runTest {
        val selector = Selector.filter(TestFilter(true)).offset(1)
        val result = mergeQueryResults(
            selector,
            { adjusted ->
                assertEquals(null, adjusted.offset)
                assertEquals(null, adjusted.limit)
                assertSame(selector.filter, adjusted.filter)
                query()
            },
            { adjusted ->
                assertEquals(selector.offset(null), adjusted)
                query()
            },
        )
        assertEquals(listOf(1, 2, 2), result.toList())
        assertEquals(4, result.totalCount)
        assertEquals(1, selector.offset)
    }

    @Test
    fun `overflowing prefix falls back to unlimited source queries`() = runTest {
        val result = mergeQueryResults<Int, Nothing>(
            Selector.offset(Int.MAX_VALUE).limit(1),
            { adjusted ->
                assertEquals(null, adjusted.offset)
                assertEquals(null, adjusted.limit)
                query()
            },
            { adjusted ->
                assertEquals(null, adjusted.limit)
                query()
            },
        )
        assertTrue(result.toList().isEmpty())
        assertEquals(4, result.totalCount)
    }
}
