package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.varabyte.kobweb.core.AppGlobals
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.PageContext
import com.varabyte.kobweb.core.RouteInfo
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.core.isExporting
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.JoinedGameSession
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.web.audio.SoundEffect
import de.mineking.hexo.web.board.GameBoardPane
import de.mineking.hexo.web.board.GameBoardViewManager
import de.mineking.hexo.web.board.JoinedGameBoardPane
import de.mineking.hexo.web.board.rememberGameBoardViewManager
import de.mineking.hexo.web.components.BackLink
import de.mineking.hexo.web.components.LoadingCard
import de.mineking.hexo.web.components.NotFoundCard
import de.mineking.hexo.web.components.TechnicalErrorCard
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberPrevious
import de.mineking.hexo.web.rememberSoundPlayer
import de.mineking.hexo.web.rememberViewerPlayerId
import org.jetbrains.compose.web.dom.Div
import de.mineking.hexo.game.model.session.Session as LiveSession

private val RouteInfo.sessionId get() = SessionId(params["id"]!!)

@InitRoute
fun initSessionPage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.Session(ctx.route.sessionId)))
}

@Page("{id}")
@Composable
fun SessionPage(ctx: PageContext) {
    if (AppGlobals.isExporting) {
        LoadingState()
        return
    }

    val boardViewManager = rememberGameBoardViewManager()
    Session(ctx.route.sessionId, boardViewManager)
}

@Composable
fun Session(id: SessionId, boardViewManager: GameBoardViewManager) {
    val hdsClient = rememberEffectiveRepositories()
    if (hdsClient == null) {
        LoadingState()
        return
    }

    val state by remember(id) { hdsClient.sessionRepository.observeSession(id) }.collectAsState()
    when (val state = state) {
        is EntityState.Loading -> LoadingState()
        is EntityState.Error -> NotFoundState()
        is EntityState.Failed -> TechnicalErrorCard()
        is EntityState.Data -> {
            val session = state.value
            val viewerPlayerId = rememberViewerPlayerId(session.players, (session as? JoinedSession)?.self)
            SessionSounds(session)
            SessionBoardPane(session, boardViewManager, viewerPlayerId)
        }
    }
}

@Composable
private fun SessionBoardPane(session: LiveSession, boardViewManager: GameBoardViewManager, viewerPlayerId: PlayerId?) {
    Div({ classes("flex", "min-h-0", "flex-1", "flex-col", "gap-3", "overflow-hidden") }) {
        when (session) {
            is GameSession -> {
                val state = session.state
                if (session is JoinedGameSession) {
                    key(session.game.id, session.game.startedAt) {
                        JoinedGameBoardPane(session, boardViewManager, viewerPlayerId)
                    }
                } else {
                    GameBoardPane(
                        game = session.game,
                        isLive = state is SessionState.InGame,
                        boardViewManager = boardViewManager,
                        viewerPlayerId = viewerPlayerId,
                    )
                }
                if (state is SessionState.Detailed.Finished) SessionFinishedOverlay(session, state, viewerPlayerId)
            }
            else -> LobbyOverlay(session, viewerPlayerId)
        }
    }
}

@Composable
private fun SessionSounds(session: SessionSnapshot) {
    val soundPlayer = rememberSoundPlayer()
    val previousState = rememberPrevious(session.id, session.state)

    if (session is GameSession) {
        val previousMoveCount = rememberPrevious(session.id, session.game.moveCount)

        LaunchedEffect(session.game.moveCount) {
            if (previousMoveCount != null && session.game.moveCount > previousMoveCount) {
                soundPlayer.play(SoundEffect.TilePlaced)
            }
        }
    }

    LaunchedEffect(session.state) {
        if (session.state is SessionState.InGame && previousState !is SessionState.InGame) {
            soundPlayer.play(SoundEffect.GameStart)
        }
        if (session.state is SessionState.Finished && previousState is SessionState.InGame) {
            soundPlayer.play(SoundEffect.GameWin)
        }
    }
}

@Composable
private fun LoadingState() {
    LoadingCard("Connecting to session...")
}

@Composable
private fun NotFoundState() {
    NotFoundCard(
        title = "Session not found",
        description = "This session may have finished, been closed, or the link may be incorrect.",
    ) {
        BackLink(AppRoute.SessionList, "Back to lobbies")
    }
}
