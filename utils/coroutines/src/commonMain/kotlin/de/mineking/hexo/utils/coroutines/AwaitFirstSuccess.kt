package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlin.coroutines.CoroutineContext

private suspend fun <T> captureRequest(
    parentContext: CoroutineContext,
    operation: suspend () -> T,
) = runCatching { operation() }.onFailure { error ->
    if (error.isFatalRequestFailure()) throw error
    if (error is CancellationException) parentContext.ensureActive()
}

enum class FirstSuccessStrategy {
    RACE,
    INPUT_ORDER,
}

/** Runs requests concurrently; [strategy] controls which successful result takes precedence. */
suspend fun <T, E : IError> awaitFirstSuccess(
    vararg operations: suspend () -> Result<T, E>,
    strategy: FirstSuccessStrategy = FirstSuccessStrategy.RACE,
) = awaitFirstSuccess(operations.toList(), strategy)

suspend fun <T, E : IError> awaitFirstSuccess(
    operations: Collection<suspend () -> Result<T, E>>,
    strategy: FirstSuccessStrategy = FirstSuccessStrategy.RACE,
): Result<T, E> = coroutineScope {
    require(operations.isNotEmpty()) { "At least one operation is required" }

    val parentContext = currentCoroutineContext()
    val pending = operations
        .map { operation -> async { captureRequest(parentContext, operation) } }
        .toMutableList()
    var lastFailure: kotlin.Result<Result<T, E>>? = null

    while (pending.isNotEmpty()) {
        val (finished, completed) = when (strategy) {
            FirstSuccessStrategy.RACE -> select {
                pending.forEach { job ->
                    job.onAwait { job to it }
                }
            }
            FirstSuccessStrategy.INPUT_ORDER -> pending.first().let { it to it.await() }
        }
        pending.remove(finished)

        val result = completed.getOrNull()
        if (result != null && result.isSuccess()) {
            pending.forEach { it.cancel() }
            return@coroutineScope result
        }

        lastFailure = completed
    }

    val failure = checkNotNull(lastFailure)
    failure.getOrNull()?.let { return@coroutineScope it }
    throw checkNotNull(failure.exceptionOrNull())
}

data class AwaitBothResults<T : Any>(
    val first: T?,
    val second: T?,
    val failures: List<Throwable>,
)

suspend fun <T : Any> awaitBothWithFailures(
    first: suspend () -> T,
    second: suspend () -> T,
): AwaitBothResults<T> = coroutineScope {
    val parentContext = currentCoroutineContext()
    val firstRequest = async { captureRequest(parentContext, first) }
    val secondRequest = async { captureRequest(parentContext, second) }

    val firstResult = captureRequest(parentContext) { firstRequest.await().getOrThrow() }
    val secondResult = captureRequest(parentContext) { secondRequest.await().getOrThrow() }

    AwaitBothResults(
        first = firstResult.getOrNull(),
        second = secondResult.getOrNull(),
        failures = listOfNotNull(firstResult.exceptionOrNull(), secondResult.exceptionOrNull()),
    )
}

/** Returns available results, using null for a failed request; rethrows when both requests fail. */
suspend fun <T : Any> awaitBothOrOne(
    first: suspend () -> T,
    second: suspend () -> T,
): Pair<T?, T?> {
    val result = awaitBothWithFailures(first, second)
    if (result.first == null && result.second == null) {
        throw checkNotNull(result.failures.lastOrNull())
    }

    return result.first to result.second
}
