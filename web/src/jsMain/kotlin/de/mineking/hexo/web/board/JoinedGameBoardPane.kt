package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideFlag
import com.varabyte.kobweb.silk.components.icons.lucide.LucideOctagonX
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTrophy
import de.mineking.hexo.board.Board
import de.mineking.hexo.board.render.compose.BoardInteraction
import de.mineking.hexo.board.render.compose.BoardViewport
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.game.playerWithColor
import de.mineking.hexo.game.model.session.JoinedGameSession
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.controls.ButtonStyle
import de.mineking.hexo.web.components.controls.Dialog
import de.mineking.hexo.web.components.solidButtonClasses
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
internal fun JoinedGameBoardPane(
    session: JoinedGameSession,
    boardViewManager: GameBoardViewManager,
    viewerPlayerId: PlayerId?,
    toolbarContent: (@Composable (JoinedGameController) -> Unit)? = null,
) {
    val controller = rememberJoinedGameController(session)
    val state = controller.state
    var confirmation by remember(session.game.id, session.game.startedAt) {
        mutableStateOf<GameExitAction?>(null)
    }
    var claimWinConfirmationOpen by remember(session.game.id, session.game.startedAt) {
        mutableStateOf(false)
    }
    val board = rememberGameBoard(state.position, boardViewManager)
    val viewport = rememberGameBoardViewport(session.game, boardViewManager)

    JoinedGameBoardContent(
        session = session,
        state = state,
        controller = controller,
        boardViewManager = boardViewManager,
        board = board,
        viewport = viewport.value,
        onViewportChange = { viewport.value = it },
        viewerPlayerId = viewerPlayerId,
        confirmationOpen = confirmation != null,
        claimWinConfirmationOpen = claimWinConfirmationOpen,
        toolbarContent = toolbarContent,
        onClaimWin = { if (!state.pending && state.canClaimWin) claimWinConfirmationOpen = true },
        onRequestExit = { action ->
            if (!state.pending && action == state.exitAction) confirmation = action
        },
    )

    GameActionConfirmations(
        session = session,
        state = state,
        exitConfirmation = confirmation,
        claimWinConfirmationOpen = claimWinConfirmationOpen,
        onDismissExit = { confirmation = null },
        onConfirmExit = { action ->
            confirmation = null
            controller.exit(action)
        },
        onDismissClaimWin = { claimWinConfirmationOpen = false },
        onConfirmClaimWin = {
            claimWinConfirmationOpen = false
            controller.claimWin()
        },
    )
}

@Composable
private fun JoinedGameBoardContent(
    session: JoinedGameSession,
    state: JoinedGameUiState,
    controller: JoinedGameController,
    boardViewManager: GameBoardViewManager,
    board: Board,
    viewport: BoardViewport,
    onViewportChange: (BoardViewport) -> Unit,
    viewerPlayerId: PlayerId?,
    confirmationOpen: Boolean,
    claimWinConfirmationOpen: Boolean,
    toolbarContent: (@Composable (JoinedGameController) -> Unit)?,
    onClaimWin: () -> Unit,
    onRequestExit: (GameExitAction) -> Unit,
) {
    val position = state.position
    BoardPane(
        board = board,
        boardViewManager = boardViewManager,
        readOnly = !state.canPlace || confirmationOpen || claimWinConfirmationOpen,
        showOpenInSandbox = false,
        viewport = viewport,
        onViewportChange = onViewportChange,
        onBoardInteraction = { interaction ->
            when (interaction) {
                is BoardInteraction.PlaceCell -> if (!confirmationOpen && !claimWinConfirmationOpen) {
                    controller.placeCell(interaction.coordinate)
                }
                is BoardInteraction.HighlightBoardInteraction -> boardViewManager.apply(interaction)
            }
        },
        toolbarContent = {
            ParticipantControls(state, onClaimWin, onRequestExit)
        },
        controlsContent = { toolbarContent?.invoke(controller) },
    ) {
        TurnIndicator(
            game = session.game,
            currentPlayer = session.game.playerWithColor(position.nextTurn.player)
                .takeIf { session.state is JoinedSessionState.Game.InGame },
            placementsRemaining = position.nextTurn.placementsRemaining,
            move = Int.MAX_VALUE,
            viewerPlayerId = viewerPlayerId,
        )
    }
}

@Composable
private fun GameActionConfirmations(
    session: JoinedGameSession,
    state: JoinedGameUiState,
    exitConfirmation: GameExitAction?,
    claimWinConfirmationOpen: Boolean,
    onDismissExit: () -> Unit,
    onConfirmExit: (GameExitAction) -> Unit,
    onDismissClaimWin: () -> Unit,
    onConfirmClaimWin: () -> Unit,
) {
    if (session.state !is JoinedSessionState.Game.InGame) return

    exitConfirmation?.let { action ->
        GameExitConfirmation(
            action = action,
            enabled = !state.pending && action == state.exitAction,
            onDismiss = onDismissExit,
            onConfirm = { onConfirmExit(action) },
        )
    }
    if (claimWinConfirmationOpen) {
        ClaimWinConfirmation(
            enabled = !state.pending && state.canClaimWin,
            onDismiss = onDismissClaimWin,
            onConfirm = onConfirmClaimWin,
        )
    }
}

@Composable
private fun ParticipantControls(
    state: JoinedGameUiState,
    onClaimWin: () -> Unit,
    onRequestExit: (GameExitAction) -> Unit,
) {
    if (state.canClaimWin) {
        BoardActionButton(
            tooltip = "Claim win",
            color = Color.Emerald,
            style = ButtonStyle.Solid,
            enabled = !state.pending,
            attrs = { classes("inline-flex", "flex-nowrap", "items-center", "gap-2") },
            onClick = onClaimWin,
        ) {
            LucideTrophy(Modifier.ariaHidden().attrsModifier { classes("size-4", "shrink-0") })
            Text("Claim win")
        }
    }
    state.exitAction?.let { action ->
        val surrender = action == GameExitAction.Surrender
        val label = if (surrender) "Surrender" else "Abort game"
        BoardActionButton(
            tooltip = label,
            color = if (surrender) Color.Rose else Color.Yellow,
            style = ButtonStyle.Solid,
            enabled = !state.pending,
            attrs = { classes("inline-flex", "flex-nowrap", "items-center", "gap-2") },
            onClick = { onRequestExit(action) },
        ) {
            GameExitIcon(action)
            Text(if (surrender) "Surrender" else "Abort")
        }
    }
    state.error?.let { message ->
        Span({
            classes("text-xs", "text-rose-300", "rounded-lg", "bg-slate-950/90", "px-3", "py-2")
            attr("role", "alert")
        }) { Text(message) }
    }
}

@Composable
private fun ClaimWinConfirmation(
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GameActionConfirmation(
        title = "Claim Win?",
        message = "Claim a win for this game? This cannot be undone.",
        actionLabel = "Claim Win",
        color = Color.Emerald,
        enabled = enabled,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    ) {
        LucideTrophy(Modifier.ariaHidden().attrsModifier { classes("size-4", "shrink-0") })
    }
}

@Composable
private fun GameExitIcon(action: GameExitAction) {
    val modifier = Modifier.ariaHidden().attrsModifier { classes("size-4", "shrink-0") }
    when (action) {
        GameExitAction.Surrender -> LucideFlag(modifier)
        GameExitAction.Abort -> LucideOctagonX(modifier)
    }
}

@Composable
private fun GameExitConfirmation(
    action: GameExitAction,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val title = when (action) {
        GameExitAction.Surrender -> "Surrender Game?"
        GameExitAction.Abort -> "Abort Game?"
    }
    val message = when (action) {
        GameExitAction.Surrender -> "Your opponent will win this game. This cannot be undone."
        GameExitAction.Abort -> "End this game without a winner? This cannot be undone."
    }
    val actionLabel = when (action) {
        GameExitAction.Surrender -> "Surrender"
        GameExitAction.Abort -> "Abort Game"
    }
    val color = when (action) {
        GameExitAction.Surrender -> Color.Rose
        GameExitAction.Abort -> Color.Yellow
    }

    GameActionConfirmation(
        title = title,
        message = message,
        actionLabel = actionLabel,
        color = color,
        enabled = enabled,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    ) {
        GameExitIcon(action)
    }
}

@Composable
private fun GameActionConfirmation(
    title: String,
    message: String,
    actionLabel: String,
    color: Color,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmIcon: @Composable () -> Unit,
) {
    Dialog(
        title = title,
        onClose = onDismiss,
        actionRow = {
            Button({
                classes(
                    "rounded-lg", "border", "border-slate-700", "px-4", "py-2", "text-sm", "text-slate-200", "hover:bg-slate-800", "cursor-pointer",
                )
                onClick { onDismiss() }
            }) { Text("Cancel") }
            Button({
                classes(
                    "inline-flex", "items-center", "gap-2", "rounded-lg", "border", "px-4", "py-2", "text-sm", "font-bold", "transition-colors",
                )
                solidButtonClasses(color, enabled)
                if (!enabled) disabled()
                onClick { onConfirm() }
            }) {
                confirmIcon()
                Text(actionLabel)
            }
        },
    ) {
        Text(message)
    }
}
