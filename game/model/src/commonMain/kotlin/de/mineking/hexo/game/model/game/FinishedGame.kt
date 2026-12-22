package de.mineking.hexo.game.model.game

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.utils.types.Entity
import kotlin.time.Instant

interface FinishedGameSnapshot : GameSnapshot, Entity<GameId>, Comparable<FinishedGameSnapshot> {
    override val url: String
    val provider: DataProvider? get() = null

    override val result: GameResult
    override val players: List<FinishedGamePlayer>

    suspend fun withPosition(): FinishedGame

    override fun compareTo(other: FinishedGameSnapshot): Int = other.finishedAt.compareTo(finishedAt)
}

val FinishedGameSnapshot.finishedAt get() = startedAt + result.duration

interface FinishedGame : FinishedGameSnapshot, Game {
    override val position: GamePosition<FinishedGameMove>
}

interface FinishedGamePlayer : Player {
    val eloChange: Int?
}

class FinishedGameMove(
    coordinate: CellCoordinate,
    player: Player,
    val timestamp: Instant,
) : GameMove(coordinate, player)
