@file:UseSerializers(GameOptionsSerializer::class)

package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.protocol.types.GameOptionsSerializer
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionCreation
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.UseSerializers
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

@Serializable
data class SessionDto(
    val id: SessionId,
    val options: GameOptions,
    val createdAt: Instant,
    val startedAt: Instant?,
    val revision: Long,
    val state: SessionStateDto,
    val players: List<SessionPlayerDto>,
    val game: GameStateDto?,
    val access: SessionAccessDto = SessionAccessDto.Spectator,
    val chat: SessionChatDto,
)

@Serializable
data class SessionSummaryDto(
    val id: SessionId,
    val options: GameOptions,
    override val createdAt: Instant,
    override val startedAt: Instant?,
    val revision: Long,
    val state: SessionStateTypeDto,
    val players: List<SessionPlayerSummaryDto>,
    val access: SessionAccessDto = SessionAccessDto.Spectator,
) : SessionCreation

@Serializable
sealed interface SessionAccessDto {
    @Serializable
    @SerialName("spectator")
    data object Spectator : SessionAccessDto

    @Serializable
    @SerialName("joinable")
    data object Joinable : SessionAccessDto

    @Serializable
    @SerialName("joined")
    data class Joined(val playerId: PlayerId) : SessionAccessDto
}

@Serializable
enum class SessionStateTypeDto { Lobby, InGame, Finished, Closed }

@Serializable
data class SessionPlayerSummaryDto(
    override val id: PlayerId,
    override val profile: ProfileReferenceDto,
    val connectionStatus: SessionPlayerConnectionStatusDto,
    override val color: CellOwner,
) : PlayerDto

fun SessionDto.toSummary() = SessionSummaryDto(
    id = id,
    options = options,
    createdAt = createdAt,
    startedAt = startedAt,
    revision = revision,
    state = when (state) {
        is SessionStateDto.Lobby -> SessionStateTypeDto.Lobby
        is SessionStateDto.InGame -> SessionStateTypeDto.InGame
        is SessionStateDto.Finished -> SessionStateTypeDto.Finished
        is SessionStateDto.Closed -> SessionStateTypeDto.Closed
    },
    players = players.map { it.toSummary() },
    access = access,
)

fun SessionPlayerDto.toSummary() = SessionPlayerSummaryDto(id, profile, connectionStatus, color)

@Serializable
data class SessionPlayerDto(
    override val id: PlayerId,
    override val profile: ProfileReferenceDto,
    val connectionStatus: SessionPlayerConnectionStatusDto,
    val clock: PlayerClockDto?,
    override val color: CellOwner,
) : PlayerDto

@Serializable
enum class SessionPlayerConnectionStatusDto(val model: SessionPlayerConnectionStatus) {
    Connected(SessionPlayerConnectionStatus.Connected),
    Orphaned(SessionPlayerConnectionStatus.Orphaned),
    Disconnected(SessionPlayerConnectionStatus.Disconnected),
}

@Serializable
sealed interface SessionStateDto {
    @Serializable
    @SerialName("closed")
    data class Closed(val games: List<FinishedGameSnapshotDto>) : SessionStateDto

    @Serializable
    @SerialName("lobby")
    data class Lobby(val readyPlayerIds: List<PlayerId>) : SessionStateDto

    sealed interface Game : SessionStateDto

    @Serializable
    @SerialName("finished")
    data class Finished(
        val result: GameResultDto,
        val rematchAcceptedPlayerIds: List<PlayerId>,
    ) : Game

    @Serializable
    @SerialName("in-game")
    data class InGame(
        val currentTurn: SessionTurnDto,
        val canAbort: Boolean,
        val canClaimWin: Boolean,
        val canOfferDraw: Boolean,
        val drawOffer: DrawOfferDto?,
    ) : Game
}

@Serializable
data class DrawOfferDto(
    val offeringPlayerId: PlayerId,
    val timestamp: Instant,
)

// Durations avoid cross-machine clock skew; the client starts on receipt, while the server enforces the actual timeout.
@Serializable
data class SessionTurnDto(
    val playerId: PlayerId,
    val placementsRemaining: Int,
    val remaining: Duration?,
)

@Serializable
sealed interface SessionSocketRequest

@Serializable
@SerialName("create")
data class SessionSocketCreateRequest(val options: GameOptions) : SessionSocketRequest

@Serializable
@SerialName("join")
data class SessionSocketJoinRequest(val id: SessionId) : SessionSocketRequest

@Serializable
@SerialName("watch")
data class SessionSocketWatchRequest(val id: SessionId) : SessionSocketRequest

@Serializable
@SerialName("unwatch")
data class SessionSocketUnwatchRequest(val id: SessionId) : SessionSocketRequest

@Serializable
@SerialName("action")
data class SessionSocketGameActionRequest(val id: SessionId, val action: GameRequestAction) : SessionSocketRequest {
    @Serializable
    sealed interface GameRequestAction {
        @Serializable
        @SerialName("place-tile")
        data class PlaceTile(val coordinate: CellCoordinate) : GameRequestAction

        @Serializable
        @SerialName("request-draw")
        data object RequestDraw : GameRequestAction

        @Serializable
        @SerialName("decline-draw")
        data object DeclineDraw : GameRequestAction

        @Serializable
        @SerialName("surrender")
        data object Surrender : GameRequestAction

        @Serializable
        @SerialName("abort")
        data object Abort : GameRequestAction

        @Serializable
        @SerialName("claim-win")
        data object ClaimWin : GameRequestAction

        @Serializable
        @SerialName("accept-rematch")
        data object AcceptRematch : GameRequestAction

        @Serializable
        @SerialName("ready")
        data object Ready : GameRequestAction
    }
}

@Serializable
sealed interface GameActionResponse<out T, out E : IError> {
    @Serializable
    @SerialName("not-found")
    data object SessionNotFound : GameActionResponse<Nothing, Nothing>

    @Serializable
    @SerialName("stale-action")
    data object StaleAction : GameActionResponse<Nothing, Nothing>

    @Serializable
    @SerialName("result")
    data class ActionResult<out T, out E : IError>(val result: Result<T, E>) : GameActionResponse<T, E>
}

@Serializable
sealed interface SessionSocketEvent

@Serializable
@SerialName("session-updated")
data class SessionSocketUpdatedEvent(val session: SessionDto) : SessionSocketEvent

@Serializable
@SerialName("lobby-list")
data class SessionSocketLobbyListEvent(val sessions: List<SessionSummaryDto>) : SessionSocketEvent

@Serializable
@SerialName("lobby-updated")
data class SessionSocketLobbyUpdatedEvent(val session: SessionSummaryDto) : SessionSocketEvent

@Serializable
@SerialName("lobby-removed")
data class SessionSocketLobbyRemovedEvent(val id: SessionId) : SessionSocketEvent

@Serializable
sealed interface PlayerClockDto {
    val model: PlayerClock

    @Serializable
    @SerialName("stopped")
    data class Stopped(val remaining: Duration) : PlayerClockDto {
        @Transient
        override val model = PlayerClock.Stopped(remaining)
    }

    @Serializable
    @SerialName("running")
    data class Running(val remaining: Duration) : PlayerClockDto {
        @Transient
        override val model = PlayerClock.Running(Clock.System.now() + remaining)
    }
}
