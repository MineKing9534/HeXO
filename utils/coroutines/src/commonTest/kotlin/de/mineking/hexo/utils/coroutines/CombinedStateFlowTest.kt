package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class CombinedStateFlowTest {
    private data object QueryError : IError

    @Test
    fun `second observation succeeds when constructing the first fails`() {
        val combined = firstSuccessOf<String, QueryError>(
            { error("observation unavailable") },
            { MutableStateFlow(EntityState.Data("healthy")) },
        )

        assertEquals(EntityState.Data("healthy"), combined.value)
    }

    @Test
    fun `first observation succeeds when constructing the second fails`() {
        val combined = firstSuccessOf<String, QueryError>(
            { MutableStateFlow(EntityState.Data("healthy")) },
            { error("observation unavailable") },
        )

        assertEquals(EntityState.Data("healthy"), combined.value)
    }

    @Test
    fun `construction failures become failed state when neither observation succeeds`() {
        val failure = IllegalStateException("first unavailable")
        val combined = firstSuccessOf<String, QueryError>(
            { throw failure },
            { error("second unavailable") },
        )

        assertSame(failure, assertIs<EntityState.Failed>(combined.value).exception)
    }

    @Test
    fun `healthy observation can finish loading after the other fails to construct`() {
        val healthy = MutableStateFlow<EntityState<String, QueryError>>(EntityState.Loading)
        val combined = firstSuccessOf<String, QueryError>(
            { error("observation unavailable") },
            { healthy },
        )

        assertEquals(EntityState.Loading, combined.value)
        healthy.value = EntityState.Data("healthy")
        assertEquals(EntityState.Data("healthy"), combined.value)
    }

    @Test
    fun `construction failure is not masked by a domain rejection`() {
        val failure = IllegalStateException("observation unavailable")
        val combined = firstSuccessOf<String, QueryError>(
            { throw failure },
            { MutableStateFlow(EntityState.Error(QueryError)) },
        )

        assertSame(failure, assertIs<EntityState.Failed>(combined.value).exception)
    }

    @Test
    fun `observation construction does not swallow cancellation`() {
        val cancellation = CancellationException("cancelled")

        assertSame(cancellation, assertFailsWith<CancellationException> {
            firstSuccessOf<String, QueryError>(
                { throw cancellation },
                { MutableStateFlow(EntityState.Data("healthy")) },
            )
        })
    }

    @Test
    fun `observation construction does not swallow fatal errors`() {
        val failure = AssertionError("fatal")

        assertSame(failure, assertFailsWith<AssertionError> {
            firstSuccessOf<String, QueryError>(
                { MutableStateFlow(EntityState.Data("healthy")) },
                { throw failure },
            )
        })
    }
}
