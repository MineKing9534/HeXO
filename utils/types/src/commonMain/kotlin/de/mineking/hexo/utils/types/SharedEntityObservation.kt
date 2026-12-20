package de.mineking.hexo.utils.types

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Owns one generation-fenced watch with handshake retries.
 * [watch] must enqueue synchronously and return its acknowledgement; only waiting may suspend.
 */
class SharedEntityObservation<T, E : IError>(
    scope: CoroutineScope,
    private val connections: suspend () -> Flow<Long?>,
    private val isConnected: (Long) -> Boolean,
    private val watch: (Long, Long) -> Deferred<Unit>,
    private val unwatch: (Long) -> Unit,
    onUpdate: (T) -> Unit = {},
    onClosed: () -> Unit,
    stopDelay: Duration = 5.seconds,
) {
    private val observation = EntityObservation<T, E>(scope, onUpdate, onClosed)
    private var connection: Long? = null
    private var established = false
    val flow = observation.flow

    init {
        observation.manage(stopDelay, onStop = ::stop) {
            connections().distinctUntilChanged().collectLatest { generation ->
                if (generation == null) stop() else runConnection(generation)
            }
        }
    }

    fun start() = observation.start()
    fun updates() = observation.updates()

    fun error(generation: Long, requestVersion: Long, state: EntityState<Nothing, E>) {
        withConnection(generation) { observation.status(state, requestVersion) }
    }

    /** Publish an unsolicited snapshot without acquiring or reviving a transport watch. */
    fun cache(generation: Long, reduce: () -> ObservationUpdate<T, E>?) = observation.locked {
        if (isConnected(generation)) observation.publish(reduce())
    }

    /** Publish a snapshot produced by the established watch, guarded by generation and connection. */
    fun update(generation: Long, reduce: () -> ObservationUpdate<T, E>?) {
        withConnection(generation) { observation.publish(reduce()) }
    }

    private fun withConnection(generation: Long, block: () -> Unit) = observation.locked {
        if (observation.closed || connection != generation || !isConnected(generation)) return@locked
        block()
    }

    private suspend fun runConnection(generation: Long) {
        val owner = acquireConnection(generation) ?: return
        try {
            watchConnection(generation)
        } finally {
            observation.locked {
                if (connection == generation) stop()
            }
        }
    }

    private fun acquireConnection(generation: Long): Long? = observation.locked {
        if (observation.closed || !isConnected(generation)) return@locked null
        if (connection != generation) {
            connection = generation
            established = false
            observation.status(EntityState.Loading)
        }
        return@locked connection
    }

    private suspend fun watchConnection(generation: Long) {
        var requestVersion = 0L
        retryObservation(onFailure = { cause -> error(generation, requestVersion, EntityState.Failed(cause)) }) {
            val response = observation.locked {
                requestVersion = observation.version
                if (established) null else watch(generation, requestVersion)
            }
            if (response != null) {
                try {
                    withTimeout(10.seconds) { response.await() }
                } finally {
                    response.cancel()
                }
            }
            observation.locked { established = true }
            awaitCancellation()
        }
    }

    private fun stop() = observation.locked {
        val previous = connection
        connection = null
        established = false
        observation.status(EntityState.Loading)
        if (previous != null && isConnected(previous)) unwatch(previous)
    }
}
