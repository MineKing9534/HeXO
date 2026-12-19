package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEyeOff
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTriangleAlert
import de.mineking.hexo.board.Board
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.render.compose.BoardContentBuilder
import de.mineking.hexo.board.render.compose.BoardInteraction
import de.mineking.hexo.board.render.compose.BoardViewport
import de.mineking.hexo.web.components.Tooltip
import de.mineking.hexo.web.components.controls.ActionButton
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Div
import org.w3c.dom.HTMLCanvasElement

@Composable
fun AnalysedBoardPane(
    board: Board,
    boardViewManager: BoardViewManager,
    readOnly: Boolean,
    plain: Boolean = false,
    showOpenInSandbox: Boolean = true,
    allowAnalyzerOverlay: Boolean,
    turn: AnalyzerTurn?,
    players: Map<CellOwner, GamePlayer>,
    viewport: BoardViewport,
    onViewportChange: (BoardViewport) -> Unit,
    onBoardInteraction: (BoardInteraction) -> Unit,
    attrs: AttrBuilderContext<HTMLCanvasElement>? = null,
    toolbarContent: (@Composable () -> Unit)? = null,
    controlsContent: (@Composable () -> Unit)? = null,
    content: BoardContentBuilder? = null,
) {
    val analyzerState = if (turn != null) rememberBoardAnalysis(board, turn) else null
    var showAnalyzerOverlay by remember { mutableStateOf(true) }
    var selectedDefenseIndex by remember(analyzerState) { mutableStateOf(0) }

    BoardPane(
        board = board,
        boardViewManager = boardViewManager,
        readOnly = readOnly,
        plain = plain,
        showOpenInSandbox = showOpenInSandbox,
        viewport = viewport,
        onViewportChange = onViewportChange,
        onBoardInteraction = onBoardInteraction,
        renderingHook = analyzerState?.takeIf { showAnalyzerOverlay && allowAnalyzerOverlay }
            ?.renderingHook(selectedDefenseIndex),
        attrs = attrs,
        toolbarContent = toolbarContent,
        controlsContent = controlsContent,
    ) {
        content?.invoke(this)

        if (analyzerState != null && turn != null && !plain) {
            AnalyzerStatusDisplay(
                state = analyzerState,
                allowAnalyzerOverlay = allowAnalyzerOverlay,
                showAnalyzerOverlay = showAnalyzerOverlay,
                onShowAnalyzerOverlayChange = { showAnalyzerOverlay = it },
                selectedDefenseIndex = selectedDefenseIndex,
                onSelectedDefenseIndexChange = { selectedDefenseIndex = it },
                effectiveTurnPlayer = players[turn.player]!!,
                otherPlayer = players[turn.player.other]!!,
            )
        }
    }
}

@Composable
private fun AnalyzerStatusDisplay(
    state: BoardAnalyzerState,
    allowAnalyzerOverlay: Boolean,
    showAnalyzerOverlay: Boolean,
    onShowAnalyzerOverlayChange: (Boolean) -> Unit,
    selectedDefenseIndex: Int,
    onSelectedDefenseIndexChange: (Int) -> Unit,
    effectiveTurnPlayer: GamePlayer,
    otherPlayer: GamePlayer,
) {
    AnalyzerStatusDisplay(
        state = state,
        analyzedPlayer = effectiveTurnPlayer,
        otherPlayer = otherPlayer,
        selectedDefenseIndex = selectedDefenseIndex,
        onSelectedDefenseIndexChange = onSelectedDefenseIndexChange,
        attrs = {
            classes(
                "absolute", "right-3", "top-3",
                "sm:right-4", "sm:top-4",
            )
        },
    ) {
        if (allowAnalyzerOverlay) {
            ActionButton(
                tooltip = if (showAnalyzerOverlay) "Hide analysis overlay" else "Show analysis overlay",
                onClick = { onShowAnalyzerOverlayChange(!showAnalyzerOverlay) },
                attrs = { classes("flex-0") },
            ) {
                if (showAnalyzerOverlay) {
                    LucideEyeOff(Modifier.ariaHidden().attrsModifier {
                        classes("size-4")
                    })
                } else {
                    LucideEye(Modifier.ariaHidden().attrsModifier {
                        classes("size-4")
                    })
                }
            }
        } else {
            Tooltip(
                text = "The forced-win overlay is disabled for live rated games",
            ) {
                Div({
                    classes(
                        "size-9", "rounded-md", "border", "shadow-lg", "backdrop-blur-xs", "grid", "place-items-center",
                        "border-amber-400/50", "bg-slate-900/90", "text-amber-300",
                    )
                    attr("role", "img")
                    attr("aria-label", "The forced-win overlay is disabled for live rated games")
                    attr("tabindex", "0")
                    onMouseDown { it.preventDefault() }
                }) {
                    LucideTriangleAlert(Modifier.ariaHidden().attrsModifier {
                        classes("size-4")
                    })
                }
            }
        }
    }
}
