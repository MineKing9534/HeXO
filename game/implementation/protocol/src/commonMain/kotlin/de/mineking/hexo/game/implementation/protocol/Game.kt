@file:UseSerializers(GameOptionsSerializer::class)

package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.protocol.types.GameOptionsSerializer
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionId
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlin.time.Instant

@Serializable
data class FinishedGameDto(
    val id: GameId,
    val sessionId: SessionId,
    val startedAt: Instant,
    val options: GameOptions,
    val result: GameResultDto,
    val players: List<FinishedGamePlayerDto>,
    val moves: List<GameMoveDto>,
)

@Serializable
data class FinishedGameSnapshotDto(
    val id: GameId,
    val sessionId: SessionId,
    val startedAt: Instant,
    val options: GameOptions,
    val result: GameResultDto,
    val players: List<FinishedGamePlayerDto>,
    val moveCount: Int,
)

fun FinishedGameDto.toSnapshot() = FinishedGameSnapshotDto(id, sessionId, startedAt, options, result, players, moves.size)

@Serializable
data class FinishedGamePlayerDto(
    override val id: PlayerId,
    override val profile: ProfileReferenceDto,
    override val color: CellOwner,
) : PlayerDto

@Serializable
data class GameStateDto(
    val id: GameId,
    val moves: List<GameMoveDto>,
)

@Serializable
data class GameMoveDto(
    val player: PlayerId,
    val coordinate: CellCoordinate,
    val timestamp: Instant,
)
