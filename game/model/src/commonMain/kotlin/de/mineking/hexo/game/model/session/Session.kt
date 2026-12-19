package de.mineking.hexo.game.model.session

import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.Game
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.TournamentMatchSnapshot
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.utils.types.Entity
import de.mineking.hexo.utils.types.EntityId
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.orThrow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.time.Instant

@JvmInline
@Serializable
value class SessionId(override val value: String) : EntityId

class SessionReference(
    private val repository: SessionRepository,
    val id: SessionId,
) {
    suspend fun retrieve() = repository.getSession(id)
        .orThrow { EntityNotFoundException() }

    fun observe() = repository.observeSession(id)
}

sealed interface SessionState {
    sealed interface Game : Detailed

    sealed interface Detailed : SessionState {
        interface Closed : SessionState.Closed, Detailed {
            val games: List<FinishedGameSnapshot>
        }

        interface Lobby : SessionState.Lobby, Detailed {
            val readyPlayers: List<SessionPlayer>
        }

        interface InGame : SessionState.InGame, Game {
            val currentTurn: SessionTurn
            val drawOffer: DrawOffer?

            fun canRequestDraw(): Boolean
        }

        interface Finished : SessionState.Finished, Game {
            val result: GameResult
            val rematchAcceptedPlayers: List<GameSessionPlayer>
        }
    }

    sealed interface Lobby : SessionState {
        companion object : Lobby
    }

    sealed interface InGame : SessionState {
        fun canAbort(): Boolean
        fun canClaimWin(): Boolean

        companion object : InGame {
            override fun canAbort() = false
            override fun canClaimWin() = false
        }
    }

    sealed interface Finished : SessionState {
        companion object : Finished
    }

    sealed interface Closed : SessionState {
        companion object : Closed
    }
}

interface SessionCreation : Comparable<SessionCreation> {
    val createdAt: Instant
    val startedAt: Instant?

    /** Non-started sessions first, then newest-created first within each group. */
    override fun compareTo(other: SessionCreation) = compareValuesBy(
        other,
        this,
        { !it.hasStarted() },
        { it.createdAt },
    )
}

fun SessionCreation.hasStarted() = startedAt != null

interface SessionSnapshot : Entity<SessionId>, SessionCreation {
    override val id: SessionId
    override val url: String
    val provider: DataProvider? get() = null
    val gameOptions: GameOptions
    val tournament: TournamentMatchSnapshot?

    val players: List<SessionPlayer>
    val state: SessionState

    override val createdAt: Instant
    override val startedAt: Instant?

    fun observe(): StateFlow<EntityState<Session, SessionQueryError>>
}

interface Session : SessionSnapshot {
    override val state: SessionState.Detailed
    val chat: SessionChat?
}

data class DrawOffer(
    val offeringPlayer: GameSessionPlayer,
    val timestamp: Instant,
)

interface GameSession : Session {
    override val players: List<GameSessionPlayer>
    override val state: SessionState.Game

    override val startedAt: Instant

    val game: SessionGame
}

enum class SessionPlayerConnectionStatus {
    Connected,
    Orphaned,
    Disconnected,
}

interface SessionPlayer : Player {
    val connectionStatus: SessionPlayerConnectionStatus
}

fun SessionPlayer.isConnected() = connectionStatus == SessionPlayerConnectionStatus.Connected

data class RatingAdjustment(
    val eloGain: Int,
    val eloLoss: Int,
)

interface GameSessionPlayer : SessionPlayer {
    val ratingAdjustment: RatingAdjustment?
    val clock: PlayerClock?
}

data class SessionTurn(
    val player: GameSessionPlayer,
    val placementsRemaining: Int,
    val clock: PlayerClock.Running?,
)

interface SessionGame : Game {
    override val players: List<GameSessionPlayer>

    override val moveCount get() = position.moves.size
}

interface SessionChat {
    val messages: List<SessionChatMessage>
}

@JvmInline
@Serializable
value class SessionChatMessageId(val value: String)

sealed interface SessionChatMessage {
    val id: SessionChatMessageId
    val timestamp: Instant

    data class Text(
        override val id: SessionChatMessageId,
        override val timestamp: Instant,
        val content: String,
        val author: SessionChatParticipant,
    ) : SessionChatMessage

    data class System(
        override val id: SessionChatMessageId,
        override val timestamp: Instant,
        val event: SessionChatSystemEvent,
    ) : SessionChatMessage
}

sealed interface SessionChatSystemEvent {
    data class DrawOffer(
        val offeringPlayer: GameSessionPlayer,
        val status: SessionChatDrawOfferStatus,
    ) : SessionChatSystemEvent

    data class GameEnded(val game: FinishedGameSnapshot) : SessionChatSystemEvent
}

enum class SessionChatDrawOfferStatus {
    Pending,
    Accepted,
    Declined,
    Cancelled,
    Ended,
}

@JvmInline
@Serializable
value class SessionChatParticipantId(val value: String)

interface SessionChatParticipant {
    val id: SessionChatParticipantId
    val type: SessionChatParticipantType
    val profile: ProfileSnapshot
}

sealed interface SessionChatParticipantType {
    data class Player(val player: SessionPlayer) : SessionChatParticipantType
    data object Spectator : SessionChatParticipantType
}
