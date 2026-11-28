package de.mineking.hexo.utils.coroutines

import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
class CombinedStateFlow<A, B, T>(
    private val first: StateFlow<A>,
    private val second: StateFlow<B>,
    private val transform: (A, B) -> T,
) : StateFlow<T> {
    override val value get() = transform(first.value, second.value)
    override val replayCache get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        combine(first, second, transform).distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}

/** Isolates failures while constructing either observation, before combining their states. */
fun <T, E : IError> firstSuccessOf(
    first: () -> StateFlow<EntityState<T, E>>,
    second: () -> StateFlow<EntityState<T, E>>,
) = firstSuccessOf(captureObservation(first), captureObservation(second))

private fun <T, E : IError> captureObservation(
    observe: () -> StateFlow<EntityState<T, E>>,
): StateFlow<EntityState<T, E>> = runCatching(observe).getOrElse { cause ->
    if (cause !is Exception || cause is CancellationException) throw cause
    MutableStateFlow<EntityState<T, E>>(EntityState.Failed(cause)).asStateFlow()
}

fun <T, E : IError> firstSuccessOf(
    first: StateFlow<EntityState<T, E>>,
    second: StateFlow<EntityState<T, E>>,
) = CombinedStateFlow(first, second) { first, second ->
    when {
        first is EntityState.Data -> first
        second is EntityState.Data -> second
        first is EntityState.Loading || second is EntityState.Loading -> EntityState.Loading
        first is EntityState.Failed -> first
        second is EntityState.Failed -> second
        first is EntityState.Error -> first
        second is EntityState.Error -> second
        else -> EntityState.Failed(IllegalStateException("failed to combine flows"))
    }
}
