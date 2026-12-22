package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Selector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FatalRequestFailureTest {
    private fun query(entries: Flow<Int> = listOf(1, 2).asFlow()): QueryResult<Int> =
        object : QueryResult<Int>, Flow<Int> by entries {
            override val totalCount = 2
        }

    @Test
    fun `fatal request errors are not treated as partial failures`() = runTest {
        val error = Error("fatal source error")
        val thrown = assertFailsWith<Error> {
            mergeQueryResults<Int, Nothing>(Selector, { throw error }, { query() })
        }
        assertEquals(error.message, thrown.message)
    }

    @Test
    fun `fatal collection errors are not treated as partial failures`() = runTest {
        val error = Error("fatal source error")
        val result = mergeQueryResults<Int, Nothing>(Selector, { query(flow { throw error }) }, { query() })
        val thrown = assertFailsWith<Error> { result.toList() }
        assertEquals(error.message, thrown.message)
        assertTrue(result.errors.isEmpty())
    }
}
