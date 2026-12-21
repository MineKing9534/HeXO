package de.mineking.hexo.game.model.game

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.Move
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.SessionReference
import de.mineking.hexo.game.model.tournament.TournamentMatchInfo
import de.mineking.hexo.game.model.tournament.TournamentReference
import de.mineking.hexo.utils.types.EntityId
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.orThrow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.time.Duration
import kotlin.time.Instant

@JvmInline
@Serializable
value class GameId(override val value: String) : EntityId

class GameReference(
    private val repository: FinishedGameRepository,
    val id: GameId,
) {
    suspend fun retrieve() = repository.getGame(id)
        .orThrow { EntityNotFoundException() }
}

interface GameDetailsSnapshot {
    val gameOptions: GameOptions
    val players: List<Player>
}

interface GameSnapshot : GameDetailsSnapshot {
    val id: GameId
    val session: SessionReference?
    val startedAt: Instant
    val result: GameResult?
    override val gameOptions: GameOptions
    val moveCount: Int
    override val players: List<Player>
}

fun GameSnapshot.playerWithColor(color: CellOwner) = players.first { it.color == color }

val GameSnapshot.finishedAt get() = result?.let { startedAt + it.duration }

interface Game : GameSnapshot {
    val position: GamePosition<GameMove>
}

@JvmInline
@Serializable
value class PlayerId(val value: String)

interface Player {
    val id: PlayerId
    val profile: ProfileSnapshot
    val elo: Int?
    val color: CellOwner
    val tournamentMatchWins: Int?
}

@Serializable
enum class GameVisibility {
    @SerialName("public") Public,
    @SerialName("private") Private,
}

sealed interface GameMode {
    data object Casual : GameMode
    data object Rated : GameMode
    data object Testing : GameMode
    data class Tournament(val tournament: TournamentMatchSnapshot) : GameMode
}

interface GameOptions {
    val mode: GameMode
    val visibility: GameVisibility
    val timeControl: TimeControl
    val firstPlayer: FirstPlayer
}

@Serializable
enum class FirstPlayer {
    @SerialName("host") Host,
    @SerialName("guest") Guest,
    @SerialName("random") Random,
    @SerialName("alternate") Alternate,
}

sealed interface GameFinishReason {
    data class Regular(val length: Int) : GameFinishReason

    data object Timeout : GameFinishReason
    data class Surrender(val surrenderingPlayer: Player) : GameFinishReason
    data class Disconnect(val disconnectedPlayer: Player) : GameFinishReason
    data object DrawAgreement : GameFinishReason
    data object Terminated : GameFinishReason
    data object Abandoned : GameFinishReason

    data class Aborted(val abortingPlayer: Player) : GameFinishReason
}

data class GameResult(
    val winner: Player?,
    val duration: Duration,
    val reason: GameFinishReason,
)

open class GameMove(
    override val coordinate: CellCoordinate,
    val player: Player,
) : Move {
    override val owner get() = player.color
}

class TournamentMatchSnapshot(
    val tournament: TournamentReference,
    val matchInfo: TournamentMatchInfo,
)
