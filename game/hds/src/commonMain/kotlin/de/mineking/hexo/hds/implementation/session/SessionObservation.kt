package de.mineking.hexo.hds.implementation.session

import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.socket.HdsSocketRequest
import de.mineking.hexo.hds.implementation.socket.SessionWatchStarted
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.ObservationUpdate
import de.mineking.hexo.utils.types.SharedEntityObservation
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CompletableDeferred

private val logger = KotlinLogging.logger {}

internal data class SessionSnapshot(val dto: SessionDto, val gameState: SessionGameStateDto)

/** Owns HDS snapshots and protocol handling; the shared observation manages watch lifetime. */
internal class SessionObservation(
    private val client: HdsApiClient,
    private val id: SessionId,
    onClosed: (SessionObservation) -> Unit,
) {
    private val socket = checkNotNull(client.client.socketClient)
    private var lastSnapshot: SessionSnapshot? = null
    private var lastData: ObservedSessionImpl? = null
    private var pendingResponse: CompletableDeferred<Unit>? = null
    private var snapshotConnection: Long? = null

    private val observation = SharedEntityObservation<ObservedSessionImpl, SessionQueryError>(
        scope = client.coroutineScope,
        connections = { client.client.awaitSocketClient().readyConnections },
        isConnected = socket::isInitialized,
        watch = { _, _ -> requestSnapshot() },
        unwatch = {
            snapshotConnection = null
            pendingResponse?.cancel()
            pendingResponse = null
            try {
                socket.request(HdsSocketRequest.UnwatchSession(id))
            } catch (cause: IllegalStateException) {
                logger.warn(cause) { "Could not enqueue unwatch for session ${id.value}" }
            }
        },
        onClosed = { onClosed(this) },
    )

    val flow = observation.flow
    fun start() = observation.start()

    fun watchStarted(connectionId: Long, event: SessionWatchStarted) {
        observation.update(connectionId) {
            val response = pendingResponse?.takeIf { it.isActive } ?: return@update null
            val update = reduce(SessionSnapshot(event.session, event.gameState))
            snapshotConnection = connectionId
            pendingResponse = null
            response.complete(Unit)
            update
        }
    }

    fun watchFailed(connectionId: Long, message: String) {
        observation.update(connectionId) {
            // Errors only belong to an outstanding handshake, never to an established watch.
            val response = pendingResponse?.takeIf { it.isActive } ?: return@update null
            logger.warn { "Failed to watch session ${id.value}: $message" }
            if (message != "session unavailable") return@update null
            pendingResponse = null
            response.complete(Unit)
            ObservationUpdate(EntityState.Error(SessionNotFoundError), terminal = true)
        }
    }

    fun update(connectionId: Long, transform: (SessionSnapshot) -> SessionSnapshot) {
        observation.update(connectionId) {
            if (snapshotConnection == connectionId) lastSnapshot?.let { reduce(transform(it)) } else null
        }
    }

    // Called under the observation's lock; transient transport states never discard these snapshots.
    private fun reduce(snapshot: SessionSnapshot): ObservationUpdate<ObservedSessionImpl, SessionQueryError> {
        val closed = snapshot.dto.players.none { it.connectionStatus == SessionPlayerConnectionStatus.Connected } &&
            (snapshot.dto.tournament == null || snapshot.dto.state is SessionStateDto.Finished)
        val session = if (closed) {
            terminalSessionOrNull { createSession(snapshot) } ?: lastData
        } else {
            createSession(snapshot)
        }
        lastSnapshot = snapshot
        lastData = session
        return ObservationUpdate(
            session?.let { EntityState.Data(it) } ?: EntityState.Error(SessionNotFoundError),
            terminal = closed,
        )
    }

    private fun createSession(snapshot: SessionSnapshot) = ObservedSessionImpl.of(client, snapshot.dto, snapshot.gameState)

    // Called under the observation's ownership lock, before any acknowledgement can arrive.
    private fun requestSnapshot(): CompletableDeferred<Unit> {
        val response = CompletableDeferred<Unit>()
        pendingResponse = response
        try {
            socket.request(HdsSocketRequest.WatchSession(id))
        } catch (cause: IllegalStateException) {
            response.cancel()
            pendingResponse = null
            throw cause
        }
        return response
    }
}
