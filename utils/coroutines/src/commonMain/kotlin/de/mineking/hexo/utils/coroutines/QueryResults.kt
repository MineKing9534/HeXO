package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.SelectorFilter
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.update

/**
 * Queries both sources concurrently, retaining available entries and recording failed requests.
 * Throws if neither source responds. Cancellation of the caller is always propagated.
 * Both sources must return entries sorted in natural order. The first source wins ties.
 * Pagination applies to the combined stream.
 * Both queries receive the original filters with offset cleared and limit widened to cover the
 * combined window. If that prefix exceeds Int.MAX_VALUE, sources are queried without a limit.
 * Errors include nested query errors and failures encountered during collection, accumulating
 * across collections of the same result.
 */
suspend fun <T : Comparable<T>, F : SelectorFilter<T>> mergeQueryResults(
    selector: Selector<T, F>,
    first: suspend (Selector<T, F>) -> QueryResult<T>,
    second: suspend (Selector<T, F>) -> QueryResult<T>,
): QueryResult<T> {
    val offset = selector.offset ?: 0
    val limit = selector.limit
    val sourceLimit = limit?.let {
        (offset.toLong() + it).takeIf { prefix -> prefix <= Int.MAX_VALUE }?.toInt()
    }
    val sourceSelector = selector.offset(null).limit(sourceLimit)
    val results = awaitBothWithFailures({ first(sourceSelector) }, { second(sourceSelector) })
    val sources = listOfNotNull(results.first, results.second)
    if (sources.isEmpty()) throw checkNotNull(results.failures.lastOrNull())

    val failures = MutableStateFlow(results.failures)
    val streams = sources.map { source ->
        source.continueOnRequestFailure { error ->
            failures.update { current -> if (error in current) current else current + error }
        }
    }
    val combined = if (streams.size == 2) streams[0].mergeOrdered(streams[1]) else streams.single()
    val entries = combined.drop(offset).let { if (limit == null) it else it.take(limit) }
    return object : QueryResult<T>, Flow<T> by entries {
        override val totalCount = sources.sumOf { it.totalCount }
        override val errors get() = (failures.value + sources.flatMap { it.errors }).distinct()
    }
}

// Isolating collection also allows a timed-out source to fail without cancelling its sibling.
@Suppress("SwallowedException", "TooGenericExceptionCaught")
private fun <T> Flow<T>.continueOnRequestFailure(onFailure: (Throwable) -> Unit): Flow<T> = channelFlow {
    val parentContext = currentCoroutineContext()
    val request = async {
        try {
            this@continueOnRequestFailure.collect { send(it) }
            null
        } catch (error: Throwable) {
            if (error.isFatalRequestFailure()) throw error
            parentContext.ensureActive()
            error
        }
    }
    val failure = try {
        request.await()
    } catch (error: CancellationException) {
        parentContext.ensureActive()
        error
    }
    failure?.let(onFailure)
}
