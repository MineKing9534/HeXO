package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.board.toGamePosition
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerSummaryDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionStateTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.DrawOffer
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.JoinableSessionSnapshot
import de.mineking.hexo.game.model.session.MutableSession
import de.mineking.hexo.game.model.session.SessionGame
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.game.model.session.SessionTurn
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient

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
    override val url = client.sessionRepository.urlOf(id)
    override val gameOptions = dto.options
    override val tournament = null

    override val createdAt = dto.createdAt
    override val startedAt = dto.startedAt

    override fun observe() = client.sessionRepository.observeSession(id)
}

internal open class SessionSnapshotImpl(client: HmdApiClient, dto: SessionSummaryDto) : BaseSessionSnapshotImpl(client, dto) {
    override val state = when (dto.state) {
        SessionStateTypeDto.Lobby -> SessionState.Lobby
        SessionStateTypeDto.InGame -> SessionState.InGame
        SessionStateTypeDto.Finished -> SessionState.Finished
    }

    override val players: List<SessionPlayer> = dto.players.map {
        SessionPlayerImpl(client, it)
    }

    companion object {
        fun of(client: HmdApiClient, dto: SessionDto): SessionSnapshot = of(client, dto.toSummary())

        fun of(client: HmdApiClient, dto: SessionSummaryDto): SessionSnapshot =
            if (dto.access == SessionAccessDto.Joinable && client.client.enableSocket) {
                JoinableSessionSnapshotImpl(client, dto)
            } else {
                SessionSnapshotImpl(client, dto)
            }
    }
}

private class JoinableSessionSnapshotImpl(client: HmdApiClient, dto: SessionSummaryDto) : SessionSnapshotImpl(client, dto), JoinableSessionSnapshot {
    override suspend fun join() = client.sessionRepository.joinSession(id)
}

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
        SessionPlayerImpl(client, it)
    }

    override val state = when (val state = dto.state) {
        is SessionStateDto.Lobby -> object : SessionState.Detailed.Lobby {
            override val readyPlayers = state.readyPlayerIds.map { id ->
                players.firstOrNull { it.id == id } ?: throw MissingSessionPlayerException()
            }
        }
        else -> error("Game sessions must use GameSessionImpl")
    }

    override val chat = SessionChatImpl(
        dto.chat,
        client.profileRepository,
        enabled = !dto.closed,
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
        client.profileRepository,
        enabled = !dto.closed,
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
                clock = state.currentTurn.expiresAt?.let { PlayerClock.Running(it) },
            )
        }
        is SessionStateDto.Finished -> object : SessionState.Detailed.Finished {
            override val result = state.result.toModel(::getPlayerById)
            override val rematchAcceptedPlayers = state.rematchAcceptedPlayerIds.map { getPlayerById(it) }
        }
    }

    override val state = gameState
    override val game: SessionGame = SessionGameImpl(this, dto, (gameState as? SessionState.Detailed.Finished)?.result)
}

private class SessionGameImpl(
    session: GameSessionImpl,
    dto: SessionDto,
    override val result: GameResult?,
) : SessionGame {
    override val id = GameId(dto.id.value)
    override val startedAt = session.startedAt

    override val options = session.gameOptions
    override val tournament = session.tournament

    override val position = checkNotNull(dto.game).moves
        .map { GameMove(it.coordinate, session.getPlayerById(it.player)) }
        .toGamePosition()

    override val players = session.players
}

private open class SessionPlayerImpl(client: HmdApiClient, dto: SessionPlayerSummaryDto) : SessionPlayer {
    constructor(client: HmdApiClient, dto: SessionPlayerDto) : this(client, dto.toSummary())

    override val id = dto.id
    override val profile = ProfileSnapshot(
        reference = dto.profile.id?.let { ProfileReference(client.profileRepository, FinishedGameRepository.Empty, it) },
        discordId = dto.profile.discordId,
        displayName = dto.profile.displayName,
        avatarUrl = dto.profile.avatarUrl,
    )
    override val connectionStatus = dto.connectionStatus.model
    override val color = dto.color
    override val elo = null
    override val tournamentMatchWins = null
}

private class GameSessionPlayerImpl(client: HmdApiClient, dto: SessionPlayerDto) : SessionPlayerImpl(client, dto), GameSessionPlayer {
    override val ratingAdjustment = null
    override val clock = dto.clock?.model
}

internal fun GameResultDto.toModel(getPlayerById: (PlayerId) -> GameSessionPlayer) = GameResult(
    winner = winnerId?.let(getPlayerById),
    duration = duration,
    reason = when (val reason = reason) {
        is GameFinishReasonDto.Regular -> GameFinishReason.Regular(reason.length)
        is GameFinishReasonDto.Timeout -> GameFinishReason.Timeout
        is GameFinishReasonDto.Surrender -> GameFinishReason.Surrender(getPlayerById(reason.surrenderingPlayerId))
        is GameFinishReasonDto.Disconnect -> GameFinishReason.Disconnect(getPlayerById(reason.disconnectedPlayerId))
        is GameFinishReasonDto.DrawAgreement -> GameFinishReason.DrawAgreement
        is GameFinishReasonDto.Terminated -> GameFinishReason.Terminated
        is GameFinishReasonDto.Abandoned -> GameFinishReason.Abandoned
        is GameFinishReasonDto.Aborted -> GameFinishReason.Aborted(getPlayerById(reason.abortingPlayerId))
    },
)
