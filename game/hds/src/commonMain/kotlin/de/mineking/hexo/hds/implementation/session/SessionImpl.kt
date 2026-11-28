package de.mineking.hexo.hds.implementation.session

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.toGamePosition
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.session.DetailedSession
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.RatingAdjustment
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionGame
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.game.model.session.SessionTurn
import de.mineking.hexo.game.model.session.hasStarted
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.Instant
import de.mineking.hexo.hds.implementation.game.GameFinishReasonDto
import de.mineking.hexo.hds.implementation.game.GameOptionsDto
import de.mineking.hexo.hds.implementation.game.GameResultDto
import de.mineking.hexo.hds.implementation.game.PlayerImpl
import de.mineking.hexo.hds.implementation.game.TournamentMatchSnapshotDto
import de.mineking.hexo.hds.implementation.game.toModel
import de.mineking.hexo.utils.types.urlOf
import kotlin.time.Duration

internal abstract class BaseSessionImpl : Session {
    internal abstract val client: HdsApiClient

    override val url get() = client.sessionRepository.urlOf(id)

    override fun observe() = client.sessionRepository.observeSession(id)
}

internal class ListSessionImpl(
    override val client: HdsApiClient,
    dto: LobbyInfoDto,
) : BaseSessionImpl() {
    override val id = dto.id
    override val gameOptions = GameOptionsDto(
        rated = dto.rated,
        visibility = GameVisibility.Public,
        timeControl = dto.timeControl,
    )

    override val createdAt = dto.createdAt
    override val startedAt = dto.startedAt
    override val state = if (hasStarted()) SessionState.InGame else SessionState.Lobby

    override val tournament = null
    override val players = createPlayerList(client, null, dto.players)
}

internal class RetrievedSessionImpl(
    override val client: HdsApiClient,
    dto: SessionDto,
) : BaseSessionImpl() {
    override val id = dto.id
    override val gameOptions = dto.gameOptions

    override val createdAt = Instant.DISTANT_PAST
    override val startedAt = if (dto.state is SessionStateDto.GameSessionState) Instant.DISTANT_PAST else null
    override val state = when (dto.state) {
        is SessionStateDto.Lobby -> SessionState.Lobby
        is SessionStateDto.InGame -> SessionState.InGame
        is SessionStateDto.Finished -> SessionState.Finished
    }

    override val tournament = dto.tournament?.toModel(client)
    override val players = createPlayerList(client, dto.tournament, dto.players)
}

internal abstract class ObservedSessionImpl : BaseSessionImpl(), DetailedSession {
    internal abstract val dto: SessionDto
    internal abstract val gameState: SessionGameStateDto

    companion object {
        internal fun of(
            client: HdsApiClient,
            dto: SessionDto,
            gameState: SessionGameStateDto,
        ) = when {
            dto.state is SessionStateDto.Lobby -> ObservedLobbySessionImpl(client, dto, dto.state, gameState)
            dto.state is SessionStateDto.GameSessionState -> ObservedGameSessionImpl(client, dto, dto.state, gameState)
            else -> error("impossible")
        }
    }
}

internal class ObservedLobbySessionImpl(
    override val client: HdsApiClient,
    override val dto: SessionDto,
    stateDto: SessionStateDto.Lobby,
    override val gameState: SessionGameStateDto,
) : ObservedSessionImpl() {
    override val id = dto.id
    override val createdAt = stateDto.createdAt
    override val startedAt = null
    override val gameOptions = dto.gameOptions
    override val tournament = dto.tournament?.toModel(client)

    override val state = SessionState.Lobby
    override val players = createPlayerList(client, dto.tournament, dto.players)
}

internal class ObservedGameSessionImpl(
    override val client: HdsApiClient,
    override val dto: SessionDto,
    stateDto: SessionStateDto.GameSessionState,
    override val gameState: SessionGameStateDto,
) : ObservedSessionImpl(), GameSession {
    internal fun getPlayerById(id: PlayerId) = players.first { it.id == id }

    override val id = dto.id
    override val gameOptions = dto.gameOptions
    override val tournament = dto.tournament?.toModel(client)

    override val createdAt = stateDto.createdAt
    override val startedAt = stateDto.startedAt

    override val players = dto.players.mapIndexed { index, data ->
        val color = gameState.playerTiles?.get(data.id)?.color ?: CellOwner.entries[index]

        GameSessionPlayerImpl(
            client = client,
            dto = data,
            color = color,
            tournamentMatchWins = dto.tournament?.let {
                when (data.profileId) {
                    it.leftProfileId -> it.leftWins
                    it.rightProfileId -> it.rightWins
                    else -> error("Inconsistent tournament snapshot")
                }
            },
            clock = playerClock(data.id, stateDto),
        )
    }

    override val state = when (stateDto) {
        is SessionStateDto.InGame -> object : SessionState.Detailed.InGame {
            override val currentTurn = SessionTurn(
                player = getPlayerById(gameState.currentTurnPlayerId!!),
                placementsRemaining = gameState.placementsRemaining,
                clock = getPlayerById(gameState.currentTurnPlayerId).clock as? PlayerClock.Running,
            )
        }

        is SessionStateDto.Finished -> object : SessionState.Detailed.Finished {
            override val result = GameResultDto(
                winningPlayerId = stateDto.winningPlayerId,
                abortedByPlayerId = stateDto.abortedByPlayerId,
                duration = stateDto.finishedAt - stateDto.startedAt,
                reason = stateDto.finishReason,
            ).toModel(players)

            override val rematchAcceptedPlayers = stateDto.rematchAcceptedPlayerIds.map { getPlayerById(it) }
        }
    }

    override val game: SessionGame = SessionGameImpl(this)

    private fun playerClock(playerId: PlayerId, state: SessionStateDto.GameSessionState): PlayerClock? {
        val control = gameOptions.timeControl
        if (control is TimeControl.Unlimited) return null

        if (state is SessionStateDto.Finished && state.finishReason == GameFinishReasonDto.Timeout && playerId != state.winningPlayerId) {
            return PlayerClock.Stopped(Duration.ZERO)
        }

        val active = playerId == gameState.currentTurnPlayerId
        val remaining = when {
            !active && control is TimeControl.Turn -> control.turnTime
            active -> gameState.currentTurnExpiresIn ?: gameState.playerTimeRemaining[playerId]
            else -> gameState.playerTimeRemaining[playerId]
        } ?: if (state is SessionStateDto.Finished && control is TimeControl.Turn) control.turnTime else return null

        return when {
            !active -> PlayerClock.Stopped(remaining)
            state is SessionStateDto.Finished -> {
                val elapsed = (state.finishedAt - gameState.receivedAt).coerceAtLeast(Duration.ZERO)
                PlayerClock.Stopped((remaining - elapsed).coerceAtLeast(Duration.ZERO))
            }
            else -> PlayerClock.Running(gameState.receivedAt + remaining)
        }
    }
}

internal class GameSessionPlayerImpl(
    client: HdsApiClient,
    dto: SessionPlayerDto,
    override val color: CellOwner,
    override val tournamentMatchWins: Int?,
    override val clock: PlayerClock?,
) : GameSessionPlayer, PlayerImpl(client.profileRepository, client.finishedGameRepository, dto) {
    override val elo = dto.elo.takeIf { it != 0 }
    override val ratingAdjustment = dto.ratingAdjustment?.let { RatingAdjustment(eloGain = it.eloGain, eloLoss = it.eloLoss) }
    override val connectionStatus = dto.connectionStatus
}

private class SessionGameImpl(session: ObservedGameSessionImpl) : SessionGame {
    override val id = (session.dto.state as SessionStateDto.GameSessionState).gameId
    override val startedAt = session.startedAt
    override val result = (session.state as? SessionState.Detailed.Finished)?.result
    override val options = session.dto.gameOptions
    override val players = session.players
    override val tournament = session.tournament
    override val position = session.gameState.cells!!.map { move ->
        GameMove(
            coordinate = CellCoordinate(move.q, move.r),
            player = session.getPlayerById(move.occupiedBy),
        )
    }.toGamePosition()
}

private fun createPlayerList(
    client: HdsApiClient,
    tournament: TournamentMatchSnapshotDto?,
    players: List<AbstractSessionPlayerDto>,
) = if (tournament == null) {
    players.mapIndexed { index, data ->
        SessionPlayerImpl(
            client = client,
            dto = data,
            color = CellOwner.entries[index],
            tournamentMatchWins = null,
        )
    }
} else {
    data class TournamentPlayer(
        override val profileId: ProfileId,
        override val displayName: String,
        val tournamentWins: Int,
    ) : AbstractSessionPlayerDto {
        private val profile = players.find { it.profileId == profileId }

        override val playerId = PlayerId("")
        override val discordId = profile?.discordId
        override val image = profile?.image
        override val elo = profile?.elo
        override val connectionStatus = profile?.connectionStatus ?: SessionPlayerConnectionStatus.Disconnected
    }

    listOf(
        TournamentPlayer(tournament.leftProfileId, tournament.leftDisplayName, tournament.leftWins),
        TournamentPlayer(tournament.rightProfileId, tournament.rightDisplayName, tournament.rightWins),
    ).mapIndexed { index, data ->
        SessionPlayerImpl(
            client = client,
            dto = data,
            color = CellOwner.entries[(index + tournament.currentGameNumber + 1) % 2],
            tournamentMatchWins = data.tournamentWins,
        )
    }
}

internal class SessionPlayerImpl(
    client: HdsApiClient,
    dto: AbstractSessionPlayerDto,
    override val color: CellOwner,
    override val tournamentMatchWins: Int?,
) : SessionPlayer, PlayerImpl(client.profileRepository, client.finishedGameRepository, dto) {
    override val connectionStatus = dto.connectionStatus
}
