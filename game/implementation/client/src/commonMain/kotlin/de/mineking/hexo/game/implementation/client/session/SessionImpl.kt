package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.toGamePosition
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.game.AbstractPlayerImpl
import de.mineking.hexo.game.implementation.client.game.FinishedGameSnapshotImpl
import de.mineking.hexo.game.implementation.client.game.toModel
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerSummaryDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionStateTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.DrawOffer
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.JoinableSessionSnapshot
import de.mineking.hexo.game.model.session.JoinedSessionSnapshot
import de.mineking.hexo.game.model.session.MutableSession
import de.mineking.hexo.game.model.session.SessionGame
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionReference
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.game.model.session.SessionTurn
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import kotlin.time.Clock

internal class MissingSessionPlayerException : RuntimeException("Session player is unavailable")

internal fun <T> terminalSessionOrNull(construct: () -> T): T? = try {
    construct()
} catch (_: MissingSessionPlayerException) {
    null
}

internal abstract class BaseSessionSnapshotImpl(
    protected val client: HmdApiClient,
    dto: SessionSummaryDto,
) : SessionSnapshot {
    val revision = dto.revision
    val access = dto.access
    override val id = dto.id
    override val provider = DataProvider.HMD
    override val url = client.sessionRepository.urlOf(id)
    override val gameOptions = dto.options

    override val createdAt = dto.createdAt
    override val startedAt = dto.startedAt

    override fun observe() = client.sessionRepository.observeSession(id)
}

internal open class SessionSnapshotImpl(client: HmdApiClient, dto: SessionSummaryDto) : BaseSessionSnapshotImpl(client, dto) {
    override val state = when (dto.state) {
        SessionStateTypeDto.Lobby -> SessionState.Lobby
        SessionStateTypeDto.InGame -> SessionState.InGame
        SessionStateTypeDto.Finished -> SessionState.Finished
        SessionStateTypeDto.Closed -> SessionState.Closed
    }

    override val players: List<SessionPlayer> = dto.players.map {
        SessionPlayerImpl(client, it)
    }

    companion object {
        fun of(client: HmdApiClient, dto: SessionDto): SessionSnapshot =
            if (dto.state is SessionStateDto.Closed) ClosedSessionSnapshotImpl(client, dto) else of(client, dto.toSummary())

        fun of(client: HmdApiClient, dto: SessionSummaryDto): SessionSnapshot = when (dto.access) {
            is SessionAccessDto.Joined -> JoinedSessionSnapshotImpl(client, dto)
            SessionAccessDto.Joinable if client.client.enableSocket -> JoinableSessionSnapshotImpl(client, dto)
            else -> SessionSnapshotImpl(client, dto)
        }
    }
}

private class ClosedSessionSnapshotImpl(client: HmdApiClient, dto: SessionDto) : BaseSessionSnapshotImpl(client, dto.toSummary()) {
    override val players = dto.players.map { SessionPlayerImpl(client, it) }
    override val state = object : SessionState.Detailed.Closed {
        override val games = (dto.state as SessionStateDto.Closed).games.map { FinishedGameSnapshotImpl(client, it) }
    }
}

private class JoinableSessionSnapshotImpl(client: HmdApiClient, dto: SessionSummaryDto) : SessionSnapshotImpl(client, dto), JoinableSessionSnapshot {
    override suspend fun join() = client.sessionRepository.joinSession(id)
}

private class JoinedSessionSnapshotImpl(client: HmdApiClient, dto: SessionSummaryDto) : SessionSnapshotImpl(client, dto), JoinedSessionSnapshot

internal abstract class BaseSessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
) : BaseSessionSnapshotImpl(client, dto.toSummary()), MutableSession

internal open class SessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : BaseSessionImpl(client, dto) {
    override val players: List<SessionPlayer> = dto.players.map {
        if (dto.state is SessionStateDto.Closed) GameSessionPlayerImpl(client, it) else SessionPlayerImpl(client, it)
    }

    override val state = when (val state = dto.state) {
        is SessionStateDto.Closed -> object : SessionState.Detailed.Closed {
            override val games = state.games.map { FinishedGameSnapshotImpl(client, it) }
        }
        is SessionStateDto.Lobby -> object : SessionState.Detailed.Lobby {
            override val readyPlayers = state.readyPlayerIds.map { id ->
                players.firstOrNull { it.id == id } ?: throw MissingSessionPlayerException()
            }
        }
        else -> error("Game sessions must use GameSessionImpl")
    }

    override val chat = SessionChatImpl(
        dto.chat,
        client,
        enabled = dto.state !is SessionStateDto.Closed,
        players = players,
        sessionId = id,
        socket = socket,
    )

    companion object {
        fun of(
            client: HmdApiClient,
            dto: SessionDto,
            socket: AbstractSocketIOClient<*, SessionSocketRequest>,
        ): MutableSession = when (val state = dto.state) {
            is SessionStateDto.Game -> GameSessionImpl(client, dto, state, socket)
            else -> SessionImpl(client, dto, socket)
        }
    }
}

internal open class GameSessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
    state: SessionStateDto.Game,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : BaseSessionImpl(client, dto), GameSession {
    override val startedAt = checkNotNull(super.startedAt)

    internal fun getPlayerById(id: PlayerId) = players.firstOrNull { it.id == id } ?: throw MissingSessionPlayerException()

    override val players: List<GameSessionPlayer> = dto.players.ifEmpty { throw MissingSessionPlayerException() }.map {
        GameSessionPlayerImpl(client, it)
    }

    override val chat = SessionChatImpl(
        dto.chat,
        client,
        enabled = true,
        players = players,
        sessionId = id,
        socket = socket,
    )

    private val gameState = when (state) {
        is SessionStateDto.InGame -> object : SessionState.Detailed.InGame {
            override fun canAbort() = state.canAbort
            override fun canClaimWin() = state.canClaimWin
            override val drawOffer = state.drawOffer?.let { DrawOffer(getPlayerById(it.offeringPlayerId), it.timestamp) }
            override fun canRequestDraw() = state.canOfferDraw
            override val currentTurn = SessionTurn(
                player = getPlayerById(state.currentTurn.playerId),
                placementsRemaining = state.currentTurn.placementsRemaining,
                clock = state.currentTurn.remaining?.let { PlayerClock.Running(Clock.System.now() + it) },
            )
        }
        is SessionStateDto.Finished -> object : SessionState.Detailed.Finished {
            override val result = state.result.toModel(::getPlayerById)
            override val rematchAcceptedPlayers = state.rematchAcceptedPlayerIds.map { getPlayerById(it) }
        }
    }

    override val state = gameState
    override val game: SessionGame = SessionGameImpl(
        this,
        SessionReference(client.sessionRepository, id),
        dto,
        (gameState as? SessionState.Detailed.Finished)?.result,
        (gameState as? SessionState.Detailed.InGame)?.currentTurn?.player?.color,
    )
}

private class SessionGameImpl(
    owner: GameSessionImpl,
    override val session: SessionReference,
    dto: SessionDto,
    override val result: GameResult?,
    initialPlayer: CellOwner?,
) : SessionGame {
    override val id = checkNotNull(dto.game).id
    override val startedAt = owner.startedAt

    override val gameOptions = owner.gameOptions
    override val position = checkNotNull(dto.game).moves
        .map { GameMove(it.coordinate, owner.getPlayerById(it.player)) }
        .toGamePosition()
        .withInitialPlayerIfEmpty(initialPlayer)

    override val players = owner.players
}

internal fun GamePosition<GameMove>.withInitialPlayerIfEmpty(initialPlayer: CellOwner?) =
    if (moves.isEmpty() && initialPlayer != null) {
        copy(nextTurn = nextTurn.copy(player = initialPlayer))
    } else {
        this
    }

private open class SessionPlayerImpl(client: HmdApiClient, dto: SessionPlayerSummaryDto) : AbstractPlayerImpl(client, dto), SessionPlayer {
    constructor(client: HmdApiClient, dto: SessionPlayerDto) : this(client, dto.toSummary())

    override val connectionStatus = dto.connectionStatus.model
}

private class GameSessionPlayerImpl(client: HmdApiClient, dto: SessionPlayerDto) : SessionPlayerImpl(client, dto), GameSessionPlayer {
    override val ratingAdjustment = null
    override val clock = dto.clock?.model
}
