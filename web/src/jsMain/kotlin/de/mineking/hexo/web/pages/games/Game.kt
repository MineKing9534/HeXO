package de.mineking.hexo.web.pages.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.core.AppGlobals
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.PageContext
import com.varabyte.kobweb.core.RouteInfo
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.core.isExporting
import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameQueryError
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.loadResult
import de.mineking.hexo.web.board.GameBoardPane
import de.mineking.hexo.web.board.GameBoardViewManager
import de.mineking.hexo.web.board.rememberGameBoardViewManager
import de.mineking.hexo.web.components.cards.LoadingCard
import de.mineking.hexo.web.components.cards.NotFoundCard
import de.mineking.hexo.web.components.cards.TechnicalErrorCard
import de.mineking.hexo.web.components.navigation.BackLink
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.map
import de.mineking.hexo.web.pages.sessions.FinishedGameOverlay
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberQueryParameter
import de.mineking.hexo.web.rememberViewerPlayerId

private val RouteInfo.gameId get() = GameId(params["id"]!!)

@InitRoute
fun initGamePage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.FinishedGame(ctx.route.gameId)))
}

@Page("{id}")
@Composable
fun GamePage(ctx: PageContext) {
    if (AppGlobals.isExporting) {
        LoadingState()
        return
    }

    val boardViewManager = rememberGameBoardViewManager()
    val gameId = ctx.route.gameId
    var move by rememberQueryParameter("move").map(
        transform = { it?.toIntOrNull() ?: Int.MAX_VALUE },
        transformBack = { it.takeIf { it < Int.MAX_VALUE }?.toString() },
    )

    LaunchedEffect(move) {
        boardViewManager.currentMove = move
    }

    LaunchedEffect(boardViewManager.currentMove) {
        move = boardViewManager.currentMove
    }

    Game(gameId, boardViewManager)
}

@Composable
fun Game(id: GameId, boardViewManager: GameBoardViewManager) {
    val hdsClient = rememberEffectiveRepositories()
    if (hdsClient == null) {
        LoadingState()
        return
    }

    var state by remember { mutableStateOf<EntityState<FinishedGame, GameQueryError>>(EntityState.Loading) }
    LaunchedEffect(id) {
        state = EntityState.Loading

        state = loadResult { hdsClient.finishedGameRepository.getGame(id) }
    }

    when (val state = state) {
        is EntityState.Loading -> LoadingState()
        is EntityState.Error -> NotFoundState()
        is EntityState.Failed -> TechnicalErrorCard()
        is EntityState.Data -> {
            val viewerPlayerId = rememberViewerPlayerId(state.value.players)
            GameBoardPane(state.value, isLive = false, boardViewManager = boardViewManager, viewerPlayerId = viewerPlayerId)
            FinishedGameOverlay(state.value, viewerPlayerId = viewerPlayerId)
        }
    }
}

@Composable
private fun LoadingState() {
    LoadingCard("Loading game...")
}

@Composable
private fun NotFoundState() {
    NotFoundCard(
        title = "Game not found",
        description = "This game does not exist, may have been removed, or the link may be incorrect.",
    ) {
        BackLink(AppRoute.FinishedGameList, "Back to games")
    }
}
