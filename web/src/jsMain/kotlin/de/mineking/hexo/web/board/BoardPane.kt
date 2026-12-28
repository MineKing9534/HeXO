package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.AppGlobals
import com.varabyte.kobweb.core.isExporting
import com.varabyte.kobweb.navigation.BasePath
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEraser
import com.varabyte.kobweb.silk.components.icons.lucide.LucideFlaskConical
import com.varabyte.kobweb.silk.components.icons.lucide.LucideHouse
import com.varabyte.kobweb.silk.components.icons.lucide.LucideMaximize
import com.varabyte.kobweb.silk.components.icons.lucide.LucideMinimize
import de.mineking.hexo.board.Board
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.binary.encodeBinary
import de.mineking.hexo.board.render.compose.BoardContentBuilder
import de.mineking.hexo.board.render.compose.BoardEditor
import de.mineking.hexo.board.render.compose.BoardInteraction
import de.mineking.hexo.board.render.compose.BoardViewport
import de.mineking.hexo.board.render.compose.DEFAULT_CELL_HOVER_COlOR
import de.mineking.hexo.board.render.image.BoardRenderingHook
import de.mineking.hexo.board.take
import de.mineking.hexo.game.model.game.Game
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.LoadingIndicator
import de.mineking.hexo.web.components.controls.ActionButton
import de.mineking.hexo.web.components.controls.ButtonSize
import de.mineking.hexo.web.components.controls.ButtonStyle
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.rememberAppLayout
import de.mineking.hexo.web.rememberTheme
import de.mineking.hexo.web.rememberWatchPartyController
import de.mineking.hexo.web.settings.SettingsKey
import de.mineking.hexo.web.settings.collectAsState
import kotlinx.browser.window
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Div
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLDivElement
import org.w3c.dom.url.URL

@Composable
fun Game.rememberPosition(move: Int): GamePosition<GameMove> {
    return remember(this, move) { position.take(move) }
}

@Composable
fun BoardActionButton(
    tooltip: String,
    enabled: Boolean = true,
    color: Color = Color.Neutral,
    style: ButtonStyle = ButtonStyle.Subtle,
    attrs: AttrBuilderContext<HTMLButtonElement>? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) = ActionButton(
    tooltip = tooltip,
    enabled = enabled,
    size = ButtonSize.Medium,
    color = color,
    style = style,
    attrs = {
        if (style == ButtonStyle.Subtle) classes("shadow-lg")
        classes("@max-[40rem]/board:px-2!")
        attrs?.invoke(this)
    },
    onClick = onClick,
    content = content,
)

@Composable
fun BoardPane(
    board: Board,
    boardViewManager: BoardViewManager,
    readOnly: Boolean,
    plain: Boolean = false,
    showOpenInSandbox: Boolean = true,
    viewport: BoardViewport,
    onViewportChange: (BoardViewport) -> Unit,
    onBoardInteraction: (BoardInteraction) -> Unit,
    renderingHook: BoardRenderingHook? = null,
    attrs: AttrBuilderContext<HTMLCanvasElement>? = null,
    toolbarContent: (@Composable () -> Unit)? = null,
    controlsContent: (@Composable () -> Unit)? = null,
    content: BoardContentBuilder? = null,
) {
    if (AppGlobals.isExporting) {
        Div({
            classes(
                "grid", "grow", "place-items-center", "rounded-2xl", "border", "border-slate-800",
                "bg-linear-to-br", "from-slate-900", "to-slate-900/30", "shadow-2xl", "shadow-black/30", "h-full",
            )
        }) {
            LoadingIndicator()
        }
        return
    }

    val readOnlyBoardHoverIndicator by SettingsKey.ReadOnlyBoardHoverIndicator.collectAsState()
    val theme by rememberTheme()

    Div({
        classes(
            "relative", "@container/board", "flex", "flex-col", "min-h-0", "min-w-0", "flex-1", "overflow-hidden", "rounded-2xl",
            "border", "border-slate-800", "shadow-2xl",
        )
        attr("data-board-pane", "")
        style { property("background-color", theme.backgroundColor.toString()) }
    }) {
        Div({ classes("relative", "min-h-0", "min-w-0", "flex-1") }) {
            BoardEditor(
                board = board,
                viewport = viewport,
                onViewportChange = onViewportChange,
                onBoardInteraction = onBoardInteraction,
                theme = theme,
                cellHoverColor = DEFAULT_CELL_HOVER_COlOR.takeIf { readOnlyBoardHoverIndicator || !readOnly },
                renderingHook = renderingHook,
                attrs = {
                    attr("width", "1200")
                    attr("height", "900")
                    classes("block", "h-full", "w-full", "touch-none")
                    attrs?.invoke(this)
                },
            ) {
                content?.invoke(this)
            }

            @Composable
            fun Edge(attrs: AttrBuilderContext<HTMLDivElement>? = null) {
                Div({
                    style {
                        variable("--hexo-background", theme.backgroundColor.toString())
                    }
                    classes("pointer-events-none", "absolute", "z-10", "from-(--hexo-background)", "via-transparent", "to-transparent")
                    attrs?.invoke(this)
                })
            }

            Edge { classes("inset-x-0", "top-0", "h-4", "bg-linear-to-b") }
            Edge { classes("inset-x-0", "bottom-0", "h-4", "bg-linear-to-t") }
            Edge { classes("inset-y-0", "left-0", "w-4", "bg-linear-to-r") }
            Edge { classes("inset-y-0", "right-0", "w-4", "bg-linear-to-l") }
        }

        BoardToolbar {
            toolbarContent?.invoke()
            DefaultBoardControls(
                board = board,
                boardViewManager = boardViewManager,
                plain = plain,
                showOpenInSandbox = showOpenInSandbox,
                viewport = viewport,
                onViewportChange = onViewportChange,
                content = controlsContent,
            )
        }
    }
}

@Composable
private fun BoardToolbar(content: @Composable () -> Unit) {
    Div({
        classes("absolute", "inset-x-0", "bottom-0", "z-20", "pointer-events-none")
        attr("role", "group")
        attr("aria-label", "Board controls")
    }) {
        Div({
            classes("absolute", "inset-x-0", "-top-4", "bottom-0", "z-0", "pointer-events-auto")
            attr("aria-hidden", "true")
        })
        Div({
            classes(
                "relative", "z-10", "flex", "flex-wrap", "items-center", "gap-2", "@min-[40rem]/board:gap-3", "p-3",
                "pointer-events-none", "[&>*]:pointer-events-auto",
            )
        }) {
            content()
        }
    }
}

@Composable
private fun DefaultBoardControls(
    board: Board,
    boardViewManager: BoardViewManager,
    plain: Boolean,
    showOpenInSandbox: Boolean,
    viewport: BoardViewport,
    onViewportChange: (BoardViewport) -> Unit,
    content: (@Composable () -> Unit)?,
) {
    Div({ classes("ml-auto", "flex", "shrink-0", "max-w-full", "flex-wrap", "justify-end", "gap-2", "@min-[40rem]/board:gap-3") }) {
        content?.invoke()
        if (boardViewManager.hasClearableHighlights) {
            BoardActionButton(tooltip = "Clear highlights", onClick = { boardViewManager.clearHighlights() }, color = Color.Yellow) {
                LucideEraser(Modifier.ariaHidden().attrsModifier {
                    classes("size-4")
                })
            }
        }

        if (showOpenInSandbox) OpenInSandboxButton(board)

        BoardActionButton(tooltip = "Reset board view", onClick = {
            onViewportChange(BoardViewport())
        }) {
            LucideHouse(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }

        BoardTransformationButton(viewport, onViewportChange)

        if (!plain) FullScreenButton()
    }
}

@Composable
private fun OpenInSandboxButton(board: Board) {
    val watchPartyController = rememberWatchPartyController()

    BoardActionButton(
        tooltip = "Open this position in the sandbox",
        onClick = {
            val url = URL("${window.location.origin}${BasePath.prependTo(AppRoute.Sandbox.href)}")
            url.searchParams.set("position", board.encodeBinary().toString())
            window.open(url.toString(), if (watchPartyController.hostWatchParty == null) "_blank" else "_self")
        },
    ) {
        LucideFlaskConical(Modifier.ariaHidden().attrsModifier {
            classes("size-4")
        })
    }
}

@Composable
private fun FullScreenButton() {
    val layout = rememberAppLayout()

    DisposableEffect(Unit) {
        val previousSupportsFullScreen = layout.supportsFullScreen

        layout.supportsFullScreen = true
        onDispose { layout.supportsFullScreen = previousSupportsFullScreen }
    }

    BoardActionButton(
        tooltip = if (layout.fullscreen) "Exit fullscreen" else "Enter fullscreen",
        onClick = { layout.fullscreen = !layout.fullscreen },
    ) {
        if (layout.fullscreen) {
            LucideMinimize(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        } else {
            LucideMaximize(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }
    }
}
