package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketUpdatedEvent
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.mapError
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Retains updates only until a create/join acknowledgement has selected its observation. */
internal class PendingSessionOperation(
    scope: CoroutineScope,
    private val socket: SessionSocketClient,
    private val id: SessionId?,
    private val observe: (SessionId) -> SessionObservation,
) {
    private val generation = socket.connectionId.value
    private val lock = SynchronizedObject()
    private val updates = mutableListOf<SessionDto>()
    private var target: Pair<SessionId, SessionObservation>? = null
    private val known = id?.let(observe)?.also { it.start() }
    private val collector = known?.let { scope.launch { it.flow.collect {} } }
    private val listener = socket.listen<SessionSocketUpdatedEvent> { event ->
        if (event.connectionId == generation && (id == null || event.data.session.id == id)) receive(event.data.session)
    }

    suspend fun <E : IError> await(
        mapQueryError: (SessionQueryError) -> E,
        request: suspend () -> Result<SessionDto, E>,
    ): Flow<EntityState<JoinedSession, E>> = try {
        val result = withTimeoutOrNull(10.seconds) { request() } ?: error("Session operation timed out")
        currentCoroutineContext().ensureActive()
        check(socket.connected.value && socket.connectionId.value == generation) {
            "Session connection is no longer current"
        }
        if (result.isSuccess()) {
            complete(result.value).joinedUpdates().map { it.mapError(mapQueryError) }
        } else {
            flowOf(EntityState.Error(result.error))
        }
    } finally {
        listener.remove()
        collector?.cancel()
    }

    private fun receive(dto: SessionDto) {
        synchronized(lock) {
            val current = target
            if (current == null) {
                updates.add(dto)
            } else if (current.first == dto.id) {
                // A dispatch may still hold this listener after the acknowledgement removes it.
                current.second.cacheUpdate(generation, dto)
            }
        }
    }

    private fun complete(dto: SessionDto): SessionObservation = synchronized(lock) {
        check(id == null || dto.id == id) { "Session acknowledgement changed session" }
        val current = known ?: observe(dto.id)
        updates.forEach { if (it.id == dto.id) current.cacheUpdate(generation, it) }
        current.acknowledge(generation, dto)
        target = dto.id to current
        updates.clear()
        current
    }
}
