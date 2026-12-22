package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.plus
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.session.AbortError
import de.mineking.hexo.game.model.session.CellOccupiedError
import de.mineking.hexo.game.model.session.ClaimWinError
import de.mineking.hexo.game.model.session.DrawAgreementError
import de.mineking.hexo.game.model.session.JoinedGameSession
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.game.model.session.NotYouTurnError
import de.mineking.hexo.game.model.session.PlacementOutOfRangeError
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal enum class GameExitAction { Abort, Surrender }
internal enum class DrawAction { Offer, Pending }

internal data class JoinedGameUiState(
    val position: GamePosition<GameMove>,
    val canPlace: Boolean,
    val exitAction: GameExitAction?,
    val drawAction: DrawAction?,
    val canRequestDraw: Boolean,
    val canClaimWin: Boolean,
    val pending: Boolean,
    val error: String?,
)

@Composable
internal fun rememberJoinedGameController(session: JoinedGameSession): JoinedGameController {
    val latestSession = rememberUpdatedState(session)
    val parentScope = rememberCoroutineScope()
    val scope = remember(session.game.id, session.game.startedAt) {
        CoroutineScope(parentScope.coroutineContext + Job(parentScope.coroutineContext[Job]))
    }
    DisposableEffect(scope) {
        onDispose { scope.cancel() }
    }
    return remember(scope) { JoinedGameController(latestSession, scope) }
}

internal class JoinedGameController(
    private val latestSession: State<JoinedGameSession>,
    private val scope: CoroutineScope,
) {
    private data class Placement(val move: GameMove, val previousMoveCount: Int)

    private val session get() = latestSession.value
    private val inGame get() = session.state as? JoinedSessionState.Game.InGame
    private var placement by mutableStateOf<Placement?>(null)
    private var pending by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    val state: JoinedGameUiState
        get() {
            val current = session
            val gameState = inGame
            val authoritative = current.game.position
            val preview = placement
            return JoinedGameUiState(
                position = if (gameState != null && preview != null && authoritative.moves.size == preview.previousMoveCount) {
                    authoritative + preview.move
                } else {
                    authoritative
                },
                canPlace = gameState != null && !pending &&
                    authoritative.nextTurn.player == current.self.color,
                exitAction = gameState?.let {
                    if (it.canAbort()) {
                        GameExitAction.Abort
                    } else {
                        GameExitAction.Surrender
                    }
                },
                drawAction = when {
                    gameState == null -> null
                    gameState.drawOffer == null -> DrawAction.Offer
                    gameState.drawOffer?.offeringPlayer?.id == current.self.id -> DrawAction.Pending
                    else -> null
                },
                canRequestDraw = gameState?.canRequestDraw() == true,
                canClaimWin = gameState?.canClaimWin() == true,
                pending = pending,
                error = error,
            )
        }

    fun placeCell(coordinate: CellCoordinate) {
        val current = session
        val gameState = inGame ?: return
        if (!state.canPlace || current.game.position.moves.any { it.coordinate == coordinate }) return

        submit(Placement(GameMove(coordinate, current.self), current.game.position.moves.size)) {
            gameState.placeTile(coordinate)
        }
    }

    fun exit(action: GameExitAction) {
        val gameState = inGame ?: return
        if (pending || action != state.exitAction) return

        submit {
            when (action) {
                GameExitAction.Abort -> gameState.abort()
                GameExitAction.Surrender -> gameState.surrender()
            }
        }
    }

    fun offerDraw() {
        val gameState = inGame ?: return
        if (pending || state.drawAction != DrawAction.Offer || !state.canRequestDraw) return
        submit { gameState.requestDraw() }
    }

    fun claimWin() {
        val gameState = inGame ?: return
        if (pending || !state.canClaimWin) return
        submit { gameState.claimWin() }
    }

    private fun submit(preview: Placement? = null, action: suspend () -> Result<Unit, *>) {
        if (pending) return
        val startedAt = session.game.startedAt
        pending = true
        placement = preview
        error = null
        scope.launch {
            try {
                withTimeout(15.seconds) {
                    when (val result = action()) {
                        is Result.Success -> preview?.let { awaitPlacement(it, startedAt) }
                        is Result.Error -> error = actionErrorMessage(result.error)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                error = "No response received. Please try again."
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                error = "Could not complete the game action. Please try again."
            } finally {
                placement = null
                pending = false
            }
        }
    }

    private suspend fun awaitPlacement(preview: Placement, startedAt: Instant) {
        // An ACK may arrive before the position update; keep the tile visible until both arrive.
        snapshotFlow { session }.first { updated ->
            updated.game.startedAt != startedAt ||
                updated.state !is JoinedSessionState.Game.InGame ||
                updated.game.position.moves.size > preview.previousMoveCount
        }
    }

    private fun actionErrorMessage(error: IError): String = when (error) {
        CellOccupiedError -> "That cell is already occupied."
        NotYouTurnError -> "It is not your turn."
        PlacementOutOfRangeError -> "That cell is outside the placement area."
        AbortError -> "This game can no longer be aborted."
        ClaimWinError -> "You cannot claim a win right now."
        DrawAgreementError.AlreadyOffered -> "A draw offer is already pending."
        DrawAgreementError.NoDrawOffer -> "There is no draw offer to respond to."
        DrawAgreementError.Cooldown -> "You must wait before offering another draw."
        DrawAgreementError.NotOpponent -> "Only the player receiving the draw offer can respond."
        else -> "The action could not be completed."
    }
}
