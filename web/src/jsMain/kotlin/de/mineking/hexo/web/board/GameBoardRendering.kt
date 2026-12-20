package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import de.mineking.hexo.board.Board
import de.mineking.hexo.board.BoardAttribute
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.focusWinningLines
import de.mineking.hexo.board.plus
import de.mineking.hexo.board.render.compose.BoardViewport
import de.mineking.hexo.board.toBoard
import de.mineking.hexo.game.model.game.Game
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.web.rememberWatchPartyController

@Composable
internal fun rememberGameBoard(position: GamePosition<GameMove>, boardViewManager: GameBoardViewManager): Board {
    return remember(position, boardViewManager.overlay) {
        val board = position.toBoard(focusWinningLines = false)
        (board + boardViewManager.overlay).apply {
            focusWinningLines()
            attributes[BoardAttribute.ShowTurnNumbers] = false
        }
    }
}

@Composable
internal fun rememberGameBoardViewport(game: Game, boardViewManager: GameBoardViewManager): MutableState<BoardViewport> {
    val viewport = remember { mutableStateOf(BoardViewport()) }
    val watchPartyController = rememberWatchPartyController()
    LaunchedEffect(game.id, game.startedAt) {
        viewport.value = BoardViewport()
        if (watchPartyController.subscribedWatchParty !is EntityState.Data<*>) {
            boardViewManager.clearHighlights()
        }
    }
    return viewport
}
