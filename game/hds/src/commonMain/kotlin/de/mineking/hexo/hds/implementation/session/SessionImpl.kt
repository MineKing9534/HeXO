package de.mineking.hexo.hds.implementation.session

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.toGamePosition
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FinishedGamePlayer
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.session.DrawOffer
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.RatingAdjustment
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionChat
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatParticipant
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.game.model.session.SessionGame
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.game.model.session.SessionReference
import de.mineking.hexo.game.model.session.SessionSnapshot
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
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.orThrow
import kotlin.time.Clock
import kotlin.time.Duration

internal abstract class BaseSessionImpl : SessionSnapshot {
    internal abstract val client: HdsApiClient

    override val provider = DataProvider.HDS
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

private class MissingSessionPlayerException : RuntimeException("Session player is unavailable")

internal fun <T : Session> terminalSessionOrNull(construct: () -> T): T? = try {
    construct()
} catch (_: MissingSessionPlayerException) {
    null
}

internal abstract class ObservedSessionImpl : BaseSessionImpl(), Session {
    companion object {
        internal fun of(
            client: HdsApiClient,
            dto: SessionDto,
            gameState: SessionGameStateDto,
            drawOfferTimestamp: Instant? = Clock.System.now(),
            systemMessages: List<HdsSessionChatSystemMessage> = emptyList(),
        ) = when (dto.state) {
            is SessionStateDto.Lobby -> ObservedLobbySessionImpl(client, dto, dto.state, systemMessages)
            is SessionStateDto.GameSessionState -> ObservedGameSessionImpl(
                client,
                dto,
                dto.state,
                gameState,
                drawOfferTimestamp,
                systemMessages,
            )
        }
    }
}

internal class ClosedSessionImpl(
    source: ObservedSessionImpl,
    history: List<FinishedGameSnapshot>,
) : ObservedSessionImpl() {
    override val client = source.client
    override val id = source.id
    override val createdAt = source.createdAt
    override val startedAt = source.startedAt
    override val gameOptions = source.gameOptions
    override val tournament = source.tournament
    override val players = source.players
    override val chat = source.chat
    override val state = object : SessionState.Detailed.Closed {
        override val games = history
    }
}

internal class ObservedFinishedGameSnapshot(
    private val client: HdsApiClient,
    source: SessionGame,
    state: SessionStateDto.Finished,
) : FinishedGameSnapshot {
    override val id = source.id
    override val provider = DataProvider.HDS
    override val session = source.session
    override val startedAt = source.startedAt
    override val options = source.options
    override val tournament = source.tournament
    override val moveCount = source.moveCount
    override val url = client.finishedGameRepository.urlOf(id)
    override val players = source.players.map<_, FinishedGamePlayer> { player ->
        object : FinishedGamePlayer, Player by player {
            override val eloChange: Int? = null
        }
    }
    override val result = GameResultDto(
        winningPlayerId = state.winningPlayerId,
        abortedByPlayerId = state.abortedByPlayerId,
        duration = state.finishedAt - state.startedAt,
        reason = state.finishReason,
    ).toModel(players)

    override suspend fun withPosition() = client.finishedGameRepository.getGame(id)
        .orThrow { EntityNotFoundException() }
}

internal class ObservedLobbySessionImpl(
    override val client: HdsApiClient,
    dto: SessionDto,
    stateDto: SessionStateDto.Lobby,
    systemMessages: List<HdsSessionChatSystemMessage>,
) : ObservedSessionImpl() {
    override val id = dto.id
    override val createdAt = stateDto.createdAt
    override val startedAt = null
    override val gameOptions = dto.gameOptions
    override val tournament = dto.tournament?.toModel(client)

    override val state = object : SessionState.Detailed.Lobby {
        override val readyPlayers: List<SessionPlayer> = emptyList()
    }
    override val players = createPlayerList(client, dto.tournament, dto.players)
    override val chat: SessionChat = SessionChatImpl(dto.chat, players, systemMessages)
}

private class ObservedGameSessionImpl(
    override val client: HdsApiClient,
    dto: SessionDto,
    stateDto: SessionStateDto.GameSessionState,
    gameState: SessionGameStateDto,
    private val drawOfferTimestamp: Instant?,
    systemMessages: List<HdsSessionChatSystemMessage>,
) : ObservedSessionImpl(), GameSession {
    fun getPlayerById(id: PlayerId) = players.firstOrNull { it.id == id } ?: throw MissingSessionPlayerException()

    override val id = dto.id
    override val gameOptions = dto.gameOptions
    override val tournament = dto.tournament?.toModel(client)

    override val createdAt = stateDto.createdAt
    override val startedAt = stateDto.startedAt

    override val players = dto.players.ifEmpty { throw MissingSessionPlayerException() }.mapIndexed { index, data ->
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
            clock = playerClock(data.id, stateDto, gameState),
        )
    }

    override val chat: SessionChat = SessionChatImpl(dto.chat, players, systemMessages)
    override val state = when (stateDto) {
        is SessionStateDto.InGame -> {
            val player = getPlayerById(gameState.currentTurnPlayerId!!)
            object : SessionState.Detailed.InGame {
                override fun canAbort() = tournament != null && game.position.moves.size <= 3
                override fun canClaimWin() = false
                override fun canRequestDraw() = drawOffer == null &&
                    gameState.turnCount >= stateDto.drawRequestAvailableAfterTurn

                override val drawOffer = stateDto.drawRequesterPlayerId?.let { playerId ->
                    DrawOffer(getPlayerById(playerId), checkNotNull(drawOfferTimestamp))
                }
                override val currentTurn = SessionTurn(
                    player = player,
                    placementsRemaining = gameState.placementsRemaining,
                    clock = player.clock as? PlayerClock.Running,
                )
            }
        }

        is SessionStateDto.Finished -> object : SessionState.Detailed.Finished {
            override val result = try {
                GameResultDto(
                    winningPlayerId = stateDto.winningPlayerId,
                    abortedByPlayerId = stateDto.abortedByPlayerId,
                    duration = stateDto.finishedAt - stateDto.startedAt,
                    reason = stateDto.finishReason,
                ).toModel(players)
            } catch (_: NoSuchElementException) {
                throw MissingSessionPlayerException()
            }

            override val rematchAcceptedPlayers = stateDto.rematchAcceptedPlayerIds.map { getPlayerById(it) }
        }
    }

    override val game: SessionGame = SessionGameImpl(this, dto, gameState)

    private fun playerClock(playerId: PlayerId, state: SessionStateDto.GameSessionState, gameState: SessionGameStateDto): PlayerClock? {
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

private class SessionGameImpl(
    source: ObservedGameSessionImpl,
    dto: SessionDto,
    gameState: SessionGameStateDto,
) : SessionGame {
    override val session = SessionReference(source.client.sessionRepository, source.id)
    override val id = (dto.state as SessionStateDto.GameSessionState).gameId
    override val startedAt = source.startedAt
    override val result = (source.state as? SessionState.Detailed.Finished)?.result
    override val options = dto.gameOptions
    override val players = source.players
    override val tournament = source.tournament
    override val position = gameState.cells!!.map { move ->
        GameMove(
            coordinate = CellCoordinate(move.q, move.r),
            player = source.getPlayerById(move.occupiedBy),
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

private class SessionChatImpl(
    dto: SessionChatDto,
    players: List<SessionPlayer>,
    systemMessages: List<HdsSessionChatSystemMessage>,
) : SessionChat {
    private val participants = dto.displayNames.mapValues { (id, name) ->
        val player = players.single { it.profile.displayName == name }
        SessionChatParticipantImpl(id, player)
    }

    override val messages: List<SessionChatMessage> = buildList {
        dto.messages.forEach { message ->
            add(
                SessionChatMessage.Text(
                    id = message.id,
                    timestamp = message.sentAt,
                    content = message.message,
                    author = checkNotNull(participants[message.senderId]),
                ),
            )
        }
        systemMessages.forEach { message ->
            add(
                SessionChatMessage.System(
                    id = message.id,
                    timestamp = message.timestamp,
                    event = when (message) {
                        is HdsSessionChatSystemMessage.DrawOffer -> SessionChatSystemEvent.DrawOffer(
                            offeringPlayer = players.firstOrNull { it.id == message.offeringPlayerId } as? GameSessionPlayer
                                ?: throw MissingSessionPlayerException(),
                            status = message.status,
                        )
                        is HdsSessionChatSystemMessage.GameEnded -> SessionChatSystemEvent.GameEnded(message.game)
                    },
                ),
            )
        }
    }.sortedBy { it.timestamp }
}

private class SessionChatParticipantImpl(
    override val id: SessionChatParticipantId,
    player: SessionPlayer,
) : SessionChatParticipant {
    override val type = SessionChatParticipantType.Player(player) // HDS only allows players to chat
    override val profile = player.profile
}
