package de.mineking.hexo.utils.coroutines

import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A synchronous projection that subscribes to its source only while collected. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
class MappedStateFlow<A, T>(
    private val source: StateFlow<A>,
    private val transform: (A) -> T,
) : StateFlow<T> {
    override val value get() = transform(source.value)
    override val replayCache get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        source.map(transform).distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}
