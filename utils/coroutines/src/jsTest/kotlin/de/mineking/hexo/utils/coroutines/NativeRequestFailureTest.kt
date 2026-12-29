package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class NativeRequestFailureTest {
    private fun networkError(): Throwable = js("new TypeError('Failed to fetch')").unsafeCast<Throwable>()

    private fun query(entries: Flow<Int> = listOf(1, 2).asFlow()): QueryResult<Int> =
        object : QueryResult<Int>, Flow<Int> by entries {
            override val totalCount = 2
        }

    @Test
    fun `merged history retains healthy source after assertion error`() = runTest {
        val error = AssertionError("source failed")
        val result = mergeQueryResults<Int, Nothing>(Selector, { throw error }, { query() })
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(2, result.totalCount)
        assertSame(error, result.errors.single())
    }

    @Test
    fun `merged history retains entries after lazy assertion error`() = runTest {
        val error = AssertionError("source failed")
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                query(flow {
                    emit(0)
                    throw error
                })
            },
            { query() },
        )
        assertEquals(listOf(0, 1, 2), result.toList())
        assertSame(error, result.errors.single())
    }

    @Test
    fun `race strategy survives Ktor fetch error wrapper`() = runTest {
        val error = Error("Fail to fetch", networkError())
        val result = awaitFirstSuccess(
            { throw error },
            {
                delay(1)
                Result.Success("healthy source")
            },
        )
        assertEquals(Result.Success("healthy source"), result)
    }

    @Test
    fun `merged history retains healthy source after Ktor fetch error wrapper`() = runTest {
        val error = Error("Fail to fetch", networkError())
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                delay(1)
                throw error
            },
            { query() },
        )
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(2, result.totalCount)
        assertSame(error, result.errors.single())
    }

    @Test
    fun `merged history retains entries after lazy Ktor fetch error wrapper`() = runTest {
        val error = Error("Fail to fetch", networkError())
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                query(flow {
                    emit(0)
                    throw error
                })
            },
            { query() },
        )
        assertEquals(listOf(0, 1, 2), result.toList())
        assertEquals(4, result.totalCount)
        assertSame(error, result.errors.single())
    }

    @Test
    fun `race strategy survives native network error`() = runTest {
        val result = awaitFirstSuccess(
            { throw networkError() },
            {
                delay(1)
                Result.Success("healthy source")
            },
        )
        assertEquals(Result.Success("healthy source"), result)
    }

    @Test
    fun `merged history retains healthy source after native network error`() = runTest {
        val error = networkError()
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            { throw error },
            {
                delay(1)
                query()
            },
        )
        assertEquals(listOf(1, 2), result.toList())
        assertEquals(2, result.totalCount)
        assertSame(error, result.errors.single())
    }

    @Test
    fun `merged history retains entries after lazy native network error`() = runTest {
        val error = networkError()
        val result = mergeQueryResults<Int, Nothing>(
            Selector,
            {
                query(flow {
                    emit(0)
                    throw error
                })
            },
            { query() },
        )
        assertEquals(listOf(0, 1, 2), result.toList())
        assertEquals(4, result.totalCount)
        assertSame(error, result.errors.single())
    }
}
