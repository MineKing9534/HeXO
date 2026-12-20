package de.mineking.hexo.game.implementation.client.session.test

import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.ObservationUpdate
import de.mineking.hexo.utils.types.SharedEntityObservation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.ZERO

class HmdSessionObservationLifecycleTest {
    private data object Error : IError

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `multiple subscribers share one watch and release it after the last subscriber leaves`() = runTest {
        val connected = MutableStateFlow<Long?>(1L)
        var watches = 0
        val unwatches = mutableListOf<Long>()
        val observation = SharedEntityObservation<String, Error>(
            scope = backgroundScope,
            connections = { connected },
            isConnected = { connected.value == it },
            watch = { _, _ ->
                watches++
                CompletableDeferred(Unit)
            },
            unwatch = { unwatches += it },
            onClosed = {},
            stopDelay = ZERO,
        )
        observation.start()
        val first = backgroundScope.launch { observation.flow.collect {} }
        val second = backgroundScope.launch { observation.flow.collect {} }
        runCurrent()
        assertEquals(1, watches)

        first.cancelAndJoin()
        runCurrent()
        assertEquals(emptyList(), unwatches)

        second.cancelAndJoin()
        runCurrent()
        assertEquals(listOf(1L), unwatches)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `connection loss and reconnect fence updates from the previous connection`() = runTest {
        val connected = MutableStateFlow<Long?>(1L)
        var watches = 0
        val observation = SharedEntityObservation<String, Error>(
            scope = backgroundScope,
            connections = { connected },
            isConnected = { connected.value == it },
            watch = { _, _ ->
                watches++
                CompletableDeferred(Unit)
            },
            unwatch = {},
            onClosed = {},
            stopDelay = ZERO,
        )
        observation.start()
        val collector = backgroundScope.launch { observation.flow.collect {} }
        runCurrent()
        observation.update(1L) { ObservationUpdate(EntityState.Data("retained session")) }

        connected.value = null
        runCurrent()
        assertEquals(EntityState.Loading, observation.flow.value)
        connected.value = 2L
        runCurrent()
        assertEquals(2, watches)
        observation.update(1L) { ObservationUpdate(EntityState.Data("stale session")) }
        assertEquals(EntityState.Loading, observation.flow.value)
        observation.update(2L) { ObservationUpdate(EntityState.Data("reconnected session")) }
        assertEquals(EntityState.Data("reconnected session"), observation.flow.value)
        collector.cancelAndJoin()
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `published session is replayed and terminal closure is final`() = runTest {
        val connected = MutableStateFlow<Long?>(1L)
        val observation = SharedEntityObservation<String, Error>(
            scope = backgroundScope,
            connections = { connected },
            isConnected = { connected.value == it },
            watch = { _, _ -> CompletableDeferred(Unit) },
            unwatch = {},
            onClosed = {},
            stopDelay = ZERO,
        )
        observation.start()
        val first = backgroundScope.launch { observation.flow.collect {} }
        runCurrent()
        observation.update(1L) { ObservationUpdate(EntityState.Data("active session")) }
        val second = backgroundScope.launch { observation.flow.collect {} }
        assertEquals(EntityState.Data("active session"), observation.flow.first())

        val terminal = EntityState.Error(Error)
        observation.update(1L) { ObservationUpdate(terminal, terminal = true) }
        connected.value = null
        runCurrent()
        observation.update(1L) { ObservationUpdate(EntityState.Data("stale session")) }
        assertEquals(terminal, observation.flow.value)
        assertIs<EntityState.Error<Error>>(observation.flow.value)
        first.cancelAndJoin()
        second.cancelAndJoin()
    }
}
