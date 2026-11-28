package de.mineking.hexo.game.model.session

import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.GameWithPosition
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.TournamentMatchSnapshot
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
        interface InGame : SessionState.InGame, Game {
            val currentTurn: SessionTurn
        }

        interface Finished : SessionState.Finished, Game {
            val result: GameResult
            val rematchAcceptedPlayers: List<GameSessionPlayer>
        }
    }

    data object Lobby : Detailed

    sealed interface InGame : SessionState {
        companion object : InGame
    }

    sealed interface Finished : SessionState {
        companion object : Finished
    }
}

interface Session : Entity<SessionId> {
    override val id: SessionId
    override val url: String
    val gameOptions: GameOptions
    val tournament: TournamentMatchSnapshot?

    val players: List<SessionPlayer>
    val state: SessionState

    val createdAt: Instant
    val startedAt: Instant?

    fun observe(): StateFlow<EntityState<DetailedSession, SessionQueryError>>
}

fun Session.hasStarted() = startedAt != null

interface DetailedSession : Session {
    override val state: SessionState.Detailed
}

interface GameSession : DetailedSession {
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

interface SessionGame : GameWithPosition {
    override val players: List<GameSessionPlayer>

    override val moveCount get() = position.moves.size
}
