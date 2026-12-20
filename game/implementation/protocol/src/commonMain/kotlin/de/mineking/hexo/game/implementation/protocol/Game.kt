@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.game.model.game.PlayerId
import kotlinx.serialization.Serializable

@Serializable
data class GameStateDto(
    val moves: List<GameMoveDto>,
)

@Serializable
data class GameMoveDto(
    val player: PlayerId,
    val coordinate: CellCoordinate,
)
