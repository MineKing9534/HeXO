package de.mineking.hexo.hds.implementation.session

import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.SessionChatDrawOfferStatus
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.Instant
import de.mineking.hexo.hds.implementation.game.GameFinishReasonDto
import de.mineking.hexo.hds.implementation.socket.HdsSocketRequest
import de.mineking.hexo.hds.implementation.socket.SessionWatchStarted
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.ObservationUpdate
import de.mineking.hexo.utils.types.SharedEntityObservation
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CompletableDeferred
import kotlin.time.Clock

private val logger = KotlinLogging.logger {}

internal data class SessionSnapshot(val dto: SessionDto, val gameState: SessionGameStateDto)

internal sealed interface HdsSessionChatSystemMessage {
    val id: SessionChatMessageId
    val timestamp: Instant

    data class DrawOffer(
        override val id: SessionChatMessageId,
        override val timestamp: Instant,
        val offeringPlayerId: PlayerId,
        val status: SessionChatDrawOfferStatus,
    ) : HdsSessionChatSystemMessage

    data class GameEnded(
        override val id: SessionChatMessageId,
        override val timestamp: Instant,
        val game: FinishedGameSnapshot,
    ) : HdsSessionChatSystemMessage
}

// HDS snapshots omit offer timestamps, so keep the active chat event with its opening move count.
private data class PendingDrawOffer(
    val message: HdsSessionChatSystemMessage.DrawOffer,
    val moveCount: Int,
)

private fun SessionDto.isObservationClosed() =
    players.none { it.connectionStatus == SessionPlayerConnectionStatus.Connected } &&
        (tournament == null || state is SessionStateDto.Finished)

private fun SessionDto.withDisconnectedPlayers(fallback: List<SessionPlayerDto> = emptyList()) = copy(
    players = players.ifEmpty { fallback }.map {
        it.copy(connection = SessionPlayerDto.SessionPlayerConnectionDto.Disconnected)
    },
)

internal class SessionObservation(
    private val client: HdsApiClient,
    private val id: SessionId,
    onClosed: (SessionObservation) -> Unit,
) {
    private val socket = checkNotNull(client.client.socketClient)
    private var lastSnapshot: SessionSnapshot? = null
    private var pendingResponse: CompletableDeferred<Unit>? = null
    private var snapshotConnection: Long? = null
    private var pendingDrawOffer: PendingDrawOffer? = null
    private var lastDrawRequestAvailableAfterTurn: Int? = null
    private val systemMessages = mutableListOf<HdsSessionChatSystemMessage>()
    private val finishedGameIds = mutableSetOf<GameId>()
    private val finishedGames = mutableMapOf<GameId, FinishedGameSnapshot>()
    private var nextSystemMessageId = 0

    private val observation = SharedEntityObservation<ObservedSessionImpl, SessionQueryError>(
        scope = client.coroutineScope,
        connections = { client.client.awaitSocketClient().readyConnections },
        isConnected = socket::isInitialized,
        watch = { _, _ -> requestSnapshot() },
        unwatch = ::unwatch,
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

    // Called while the shared observation serializes updates; transient transport states retain snapshots.
    private fun reduce(snapshot: SessionSnapshot): ObservationUpdate<ObservedSessionImpl, SessionQueryError> {
        val closed = snapshot.dto.isObservationClosed()
        val session = if (!closed) {
            createSession(snapshot)
        } else {
            val previous = lastSnapshot
            val sameGame = (snapshot.dto.state as? SessionStateDto.GameSessionState)?.gameId ==
                (previous?.dto?.state as? SessionStateDto.GameSessionState)?.gameId
            val terminalSnapshot = snapshot.copy(
                dto = snapshot.dto.withDisconnectedPlayers(previous?.dto?.players.orEmpty()),
                gameState = snapshot.gameState.copy(
                    playerTiles = snapshot.gameState.playerTiles ?: previous?.takeIf { sameGame }?.gameState?.playerTiles,
                ),
            )
            // Validate before applying synthetic chat events; rejected snapshots must not alter retained history.
            val valid = terminalSessionOrNull {
                ObservedSessionImpl.of(client, terminalSnapshot.dto, terminalSnapshot.gameState)
            } != null
            if (valid) {
                createSession(terminalSnapshot)
            } else {
                previous?.let { createSession(SessionSnapshot(it.dto.withDisconnectedPlayers(), it.gameState)) }
            }
        }
        lastSnapshot = snapshot
        return ObservationUpdate(
            session?.let {
                EntityState.Data(if (closed) ClosedSessionImpl(it, finishedGames.values.sorted()) else it)
            } ?: EntityState.Error(SessionNotFoundError),
            terminal = closed,
        )
    }

    private fun createSession(snapshot: SessionSnapshot): ObservedSessionImpl {
        val validated = ObservedSessionImpl.of(client, snapshot.dto, snapshot.gameState)
        when (val state = snapshot.dto.state) {
            is SessionStateDto.Lobby -> {
                resolveDrawOffer(SessionChatDrawOfferStatus.Ended)
                lastDrawRequestAvailableAfterTurn = null
            }
            is SessionStateDto.InGame -> updateDrawOffer(state, snapshot.gameState)
            is SessionStateDto.Finished -> {
                val drawStatus = when {
                    state.finishReason == GameFinishReasonDto.DrawAgreement -> SessionChatDrawOfferStatus.Accepted
                    pendingDrawOffer?.let { snapshot.gameState.cells.orEmpty().size > it.moveCount } == true ->
                        SessionChatDrawOfferStatus.Cancelled
                    else -> SessionChatDrawOfferStatus.Ended
                }
                resolveDrawOffer(drawStatus)
                val game = ObservedFinishedGameSnapshot(client, (validated as GameSession).game, state)
                if (state.finishReason != GameFinishReasonDto.Aborted) {
                    finishedGames[state.gameId] = game
                }
                if (finishedGameIds.add(state.gameId)) {
                    appendSystemMessage(
                        HdsSessionChatSystemMessage.GameEnded(
                            id = newSystemMessageId(),
                            timestamp = snapshot.gameState.receivedAt,
                            game = game,
                        ),
                    )
                } else {
                    val index = systemMessages.indexOfFirst {
                        it is HdsSessionChatSystemMessage.GameEnded && it.game.id == state.gameId
                    }
                    val message = systemMessages.getOrNull(index) as? HdsSessionChatSystemMessage.GameEnded
                    if (message != null) systemMessages[index] = message.copy(game = game)
                }
            }
        }
        return ObservedSessionImpl.of(
            client,
            snapshot.dto,
            snapshot.gameState,
            pendingDrawOffer?.message?.timestamp,
            systemMessages.toList(),
        )
    }

    private fun updateDrawOffer(state: SessionStateDto.InGame, gameState: SessionGameStateDto) {
        val requesterId = state.drawRequesterPlayerId
        val activeOffer = pendingDrawOffer
        if (requesterId == null) {
            val previousCooldown = lastDrawRequestAvailableAfterTurn
            val declined = activeOffer != null && previousCooldown != null &&
                state.drawRequestAvailableAfterTurn > previousCooldown
            val cancelledByMove = activeOffer != null &&
                gameState.cells.orEmpty().size > activeOffer.moveCount
            val status = when {
                declined -> SessionChatDrawOfferStatus.Declined
                cancelledByMove -> SessionChatDrawOfferStatus.Cancelled
                else -> SessionChatDrawOfferStatus.Ended
            }
            resolveDrawOffer(status)
            lastDrawRequestAvailableAfterTurn = state.drawRequestAvailableAfterTurn
            return
        }

        if (requesterId != activeOffer?.message?.offeringPlayerId) {
            resolveDrawOffer(SessionChatDrawOfferStatus.Ended)
            val message = HdsSessionChatSystemMessage.DrawOffer(
                id = newSystemMessageId(),
                timestamp = Clock.System.now(),
                offeringPlayerId = requesterId,
                status = SessionChatDrawOfferStatus.Pending,
            )
            appendSystemMessage(message)
            pendingDrawOffer = PendingDrawOffer(message, gameState.cells.orEmpty().size)
        }
        lastDrawRequestAvailableAfterTurn = state.drawRequestAvailableAfterTurn
    }

    private fun resolveDrawOffer(status: SessionChatDrawOfferStatus) {
        val activeOffer = pendingDrawOffer ?: return
        val index = systemMessages.indexOfFirst { it.id == activeOffer.message.id }
        if (index >= 0) systemMessages[index] = activeOffer.message.copy(status = status)
        pendingDrawOffer = null
    }

    private fun newSystemMessageId() = SessionChatMessageId("hds-system-${nextSystemMessageId++}")

    private fun appendSystemMessage(message: HdsSessionChatSystemMessage) {
        systemMessages += message
        if (systemMessages.size > 100) systemMessages.removeAt(0)
    }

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

    private fun unwatch(generation: Long) {
        snapshotConnection = null
        pendingResponse?.cancel()
        pendingResponse = null
        if (!socket.isInitialized(generation)) return
        try {
            socket.request(HdsSocketRequest.UnwatchSession(id))
        } catch (cause: IllegalStateException) {
            logger.warn(cause) { "Could not enqueue unwatch for session ${id.value}" }
        }
    }
}
