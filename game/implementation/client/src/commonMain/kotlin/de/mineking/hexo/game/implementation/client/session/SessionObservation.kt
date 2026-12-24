package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketUnwatchRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketWatchRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.MutableSession
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.ObservationUpdate
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.SharedEntityObservation
import de.mineking.hexo.utils.types.isSuccess
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.milliseconds

/** Session snapshots and protocol conversion; watch lifetime is shared with HDS. */
internal class SessionObservation(
    private val client: HmdApiClient,
    private val socket: SessionSocketClient,
    private val id: SessionId,
    onUpdate: (MutableSession) -> Unit,
    onClosed: () -> Unit,
) {
    private var snapshot: SessionDto? = null

    private val observation = SharedEntityObservation<MutableSession, SessionQueryError>(
        scope = client.coroutineScope,
        connections = {
            combine(socket.connected, socket.connectionId) { connected, generation -> generation.takeIf { connected } }
        },
        isConnected = { socket.connected.value && socket.connectionId.value == it },
        watch = ::requestSnapshot,
        unwatch = ::unwatch,
        onUpdate = onUpdate,
        onClosed = onClosed,
        stopDelay = 500.milliseconds,
    )

    val flow = observation.flow

    fun start() = observation.start()

    fun joinedUpdates(): Flow<EntityState<JoinedSession, SessionQueryError>> = observation.updates().map { state ->
        when (state) {
            is EntityState.Data -> when (val session = state.value) {
                is JoinedSession -> EntityState.Data(session)
                else -> EntityState.Failed(IllegalStateException("Session access is no longer joined"))
            }
            is EntityState.Error -> state
            is EntityState.Failed -> state
            is EntityState.Loading -> state
        }
    }

    fun update(generation: Long, dto: SessionDto) {
        if (dto.state is SessionStateDto.Closed) {
            cacheUpdate(generation, dto)
        } else {
            observation.update(generation) { reduce(dto) }
        }
    }

    fun cacheUpdate(generation: Long, dto: SessionDto) {
        observation.cache(generation) { reduce(dto) }
    }

    fun acknowledge(generation: Long, dto: SessionDto) {
        observation.cache(generation) { reduce(dto, refineTerminal = true) }
        start()
    }

    private fun requestSnapshot(generation: Long, version: Long): Deferred<Unit> =
        client.coroutineScope.async(start = CoroutineStart.UNDISPATCHED) {
            val result = socket.requestAwait<Result<SessionDto, SessionQueryError>>(SessionSocketWatchRequest(id))
            currentCoroutineContext().ensureActive()
            if (result.isSuccess()) {
                observation.update(generation) { reduce(result.value) }
            } else {
                observation.error(generation, version, EntityState.Error(result.error))
            }
        }

    private fun unwatch(generation: Long) {
        if (!socket.connected.value || socket.connectionId.value != generation) return
        try {
            socket.request(SessionSocketUnwatchRequest(id))
        } catch (_: IllegalStateException) {
            // The physical connection closed before cleanup could be queued.
        }
    }

    // Revisions and joined access are independent of acknowledgement order.
    private fun reduce(
        incoming: SessionDto,
        refineTerminal: Boolean = false,
    ): ObservationUpdate<MutableSession, SessionQueryError>? {
        require(incoming.id == id) { "Session acknowledgement changed session" }
        val previous = snapshot

        if (previous != null && incoming.revision < previous.revision && previous.access == incoming.access) return null
        if (previous?.state is SessionStateDto.Closed && !refineTerminal) return null

        val result = previous?.takeIf {
            it.revision > incoming.revision || (it.state is SessionStateDto.Closed && incoming.state !is SessionStateDto.Closed)
        } ?: incoming
        val joined = (incoming.access as? SessionAccessDto.Joined)
            ?: (previous?.access as? SessionAccessDto.Joined)
        // Joined access survives acknowledgement races, but not removal from the current roster.
        val access = joined?.takeIf { access ->
            (result.state is SessionStateDto.Closed && result.players.isEmpty()) || result.players.any { it.id == access.playerId }
        } ?: result.access
        val dto = result.copy(
            access = access,
            // A terminal event may precede the command ack that supplies the joined roster.
            players = if (result.state is SessionStateDto.Closed) {
                result.players.ifEmpty { previous?.players.orEmpty().ifEmpty { incoming.players } }
            } else {
                result.players
            },
        )
        val session = selectSession(dto)
        snapshot = dto
        return ObservationUpdate(
            session?.let { EntityState.Data(it) } ?: EntityState.Error(SessionNotFoundError),
            terminal = dto.state is SessionStateDto.Closed,
        )
    }

    private fun selectSession(result: SessionDto): MutableSession? {
        if (result.state !is SessionStateDto.Closed) return createSession(result)
        return terminalSessionOrNull { createSession(result) }
    }

    private fun createSession(dto: SessionDto): MutableSession = when (val access = dto.access) {
        is SessionAccessDto.Joined -> JoinedSessionImpl.of(client, dto, access.playerId, socket)
        is SessionAccessDto.Joinable -> JoinableSessionImpl.of(client, dto, socket)
        is SessionAccessDto.Spectator -> SessionImpl.of(client, dto, socket)
    }
}
