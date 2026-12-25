package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.borderColor
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronLeft
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronRight
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.DEFAULT_MOVES_PER_TURN
import de.mineking.hexo.board.Move
import de.mineking.hexo.board.render.compose.BoardContentBuilder
import de.mineking.hexo.board.render.compose.BoardInteraction
import de.mineking.hexo.board.render.compose.BoardScope
import de.mineking.hexo.board.render.compose.BoardViewport
import de.mineking.hexo.board.render.image.theme.withAlpha
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.game.FinishedGamePlayer
import de.mineking.hexo.game.model.game.Game
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.game.TournamentMatchSnapshot
import de.mineking.hexo.game.model.game.playerWithColor
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.tournament.requiredWins
import de.mineking.hexo.web.components.PlayerYouBadge
import de.mineking.hexo.web.components.Tooltip
import de.mineking.hexo.web.components.controls.Slider
import de.mineking.hexo.web.css
import de.mineking.hexo.web.layout.rememberAppLayout
import de.mineking.hexo.web.pages.sessions.SessionPlayerIcon
import de.mineking.hexo.web.playerColor
import de.mineking.hexo.web.playerCssColor
import de.mineking.hexo.web.rememberTheme
import de.mineking.hexo.web.settings.SettingsKey
import de.mineking.hexo.web.settings.TimerDecimalDisplayMode
import de.mineking.hexo.web.settings.collectAsState
import kotlinx.browser.window
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.css.backgroundColor
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLSpanElement
import org.w3c.dom.events.EventListener
import org.w3c.dom.events.KeyboardEvent
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
fun GameBoardPane(
    game: Game,
    isLive: Boolean,
    plain: Boolean = false,
    boardViewManager: GameBoardViewManager,
    viewerPlayerId: PlayerId? = null,
    toolbarContent: (@Composable () -> Unit)? = null,
    content: BoardContentBuilder? = null,
) {
    val viewport = rememberGameBoardViewport(game, boardViewManager)
    val currentMove = boardViewManager.currentMove
    val position = game.rememberPosition(currentMove)
    val allowAnalyzerOverlay = !isLive || game.gameOptions.mode !is GameMode.Tournament

    val shouldAnalyze by SettingsKey.SessionAnalyzer.collectAsState()
    val analyzerTurn = if (shouldAnalyze && (isLive || currentMove < game.moveCount)) {
        AnalyzerTurn(position.nextTurn.player, position.nextTurn.placementsRemaining)
    } else {
        null
    }

    val board = rememberGameBoard(position, boardViewManager)

    AnalysedBoardPane(
        board = board,
        boardViewManager = boardViewManager,
        readOnly = true,
        plain = plain,
        allowAnalyzerOverlay = allowAnalyzerOverlay,
        turn = analyzerTurn,
        players = game.players.associate { it.color to it.gamePlayer },
        viewport = viewport.value,
        onViewportChange = { viewport.value = it },
        onBoardInteraction = { interaction ->
            when (interaction) {
                is BoardInteraction.PlaceCell -> Unit
                is BoardInteraction.HighlightBoardInteraction -> boardViewManager.apply(interaction)
            }
        },
        toolbarContent = {
            if (!plain) MoveControls(boardViewManager, game.moveCount)
        },
        controlsContent = toolbarContent,
    ) {
        content?.invoke(this)

        if (!plain) {
            TurnIndicator(
                game,
                game.playerWithColor(position.nextTurn.player)
                    .takeIf { (!isLive && currentMove != Int.MAX_VALUE) || game.result == null },
                position.nextTurn.placementsRemaining,
                currentMove,
                viewerPlayerId,
            )
            MoveKeyboardShortcuts(
                boardViewManager = boardViewManager,
                moves = game.position.moves,
                viewport = viewport,
            )
        }
    }
}

@Composable
private fun MoveControls(boardViewManager: GameBoardViewManager, totalMoves: Int) {
    Div({
        classes("flex", "shrink-0", "items-center", "gap-2", "@min-[40rem]/board:gap-3")
    }) {
        BoardActionButton(
            enabled = boardViewManager.currentMove > 0,
            tooltip = "Previous move",
            onClick = { boardViewManager.currentMove = previousMove(boardViewManager.currentMove, totalMoves) },
        ) {
            LucideChevronLeft(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }

        BoardActionButton(
            enabled = boardViewManager.currentMove < totalMoves,
            tooltip = "Next move",
            onClick = { boardViewManager.currentMove = nextMove(boardViewManager.currentMove, totalMoves) },
        ) {
            LucideChevronRight(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }
    }
    MoveSliderPanel(boardViewManager, totalMoves)
}

@Composable
private fun MoveSliderPanel(boardViewManager: GameBoardViewManager, totalMoves: Int) {
    val currentMove = boardViewManager.currentMove.coerceIn(0, totalMoves)

    Div({
        classes(
            "order-last", "flex", "min-w-0", "basis-full", "flex-1",
            "@min-[40rem]/board:order-none", "@min-[40rem]/board:basis-40", "@min-[40rem]/board:min-w-40",
            "items-center", "gap-2", "rounded-lg", "border",
            "border-slate-700/70", "bg-slate-950/85", "pr-3", "shadow-md", "backdrop-blur-xs",
        )
    }) {
        Div {
            MoveIndicatorButton(
                currentMove = currentMove,
                totalMoves = totalMoves,
                onClick = { boardViewManager.currentMove = Int.MAX_VALUE },
            )
        }

        Div({ classes("flex", "h-9", "min-w-0", "flex-1", "items-center") }) {
            Slider(
                value = currentMove.toFloat(),
                range = 0f..totalMoves.toFloat(),
                step = 1f,
                onValueChange = {
                    val move = it.toInt().coerceIn(0, totalMoves)
                    boardViewManager.currentMove = if (move == totalMoves) Int.MAX_VALUE else move
                },
            ) {
                attr("aria-label", "Select move")
                if (totalMoves == 0) disabled()
                onKeyDown { it.stopPropagation() }
            }
        }
    }
}

@Composable
private fun MoveIndicatorButton(currentMove: Int, totalMoves: Int, onClick: () -> Unit) {
    val reviewingHistory = currentMove < totalMoves
    Tooltip(text = "Return to latest move".takeIf { reviewingHistory }) {
        Button({
            classes(
                "inline-flex", "h-9", "shrink-0", "cursor-pointer", "items-center", "gap-2", "rounded-md",
                "px-2.5", "transition-colors", "hover:bg-slate-900/85",
            )
            attr("aria-label", if (reviewingHistory) "Return to latest move" else "Latest move")
            onClick { onClick() }
        }) {
            Span({ classes("text-[10px]", "font-semibold", "uppercase", "tracking-[0.16em]", "text-slate-400") }) {
                Text("Move")
            }
            Span({ classes("flex", "items-baseline", "gap-1", "tabular-nums") }) {
                Span({ classes("text-sm", "font-extrabold", if (reviewingHistory) "text-amber-200" else "text-slate-100") }) {
                    Text("$currentMove")
                }
                Span({ classes("text-[10px]", "font-medium", "text-slate-600") }) { Text("/") }
                Span({ classes("text-xs", "font-semibold", "text-slate-400") }) { Text("$totalMoves") }
            }
        }
    }
}

@Composable
private fun BoardScope.MoveKeyboardShortcuts(
    boardViewManager: GameBoardViewManager,
    moves: List<Move>,
    viewport: MutableState<BoardViewport>,
) {
    val totalMoves by rememberUpdatedState(moves.size)
    val currentMoves by rememberUpdatedState(moves)
    val currentRenderLayout by rememberUpdatedState(renderLayout)

    DisposableEffect(boardViewManager.currentMove) {
        val keyDown = EventListener { event ->
            if (event !is KeyboardEvent) return@EventListener
            if (event.altKey || event.ctrlKey || event.metaKey) return@EventListener
            if ((event.target as? HTMLElement)?.isContentEditable == true) return@EventListener
            val numberShortcut = event.numberShortcut

            when {
                event.key == "ArrowLeft" -> {
                    event.preventDefault()
                    boardViewManager.currentMove = previousMove(boardViewManager.currentMove, totalMoves)
                }
                event.key == "ArrowRight" -> {
                    event.preventDefault()
                    boardViewManager.currentMove = nextMove(boardViewManager.currentMove, totalMoves)
                }
                numberShortcut != null -> {
                    event.preventDefault()
                    val max = boardViewManager.currentMove.coerceIn(0, currentMoves.size)
                    if (numberShortcut > max) return@EventListener

                    val coordinate = currentMoves[max - numberShortcut].coordinate
                    val current = viewport.value
                    val point = currentRenderLayout.run { coordinate.toPixel() }
                    viewport.value = current.copy(center = point)
                }
            }
        }

        window.addEventListener("keydown", keyDown)
        onDispose { window.removeEventListener("keydown", keyDown) }
    }
}

private val KeyboardEvent.numberShortcut: Int?
    get() = when {
        code.startsWith("Digit") -> code.removePrefix("Digit").toIntOrNull()
        code.startsWith("Numpad") -> code.removePrefix("Numpad").toIntOrNull()
        else -> key.toIntOrNull()
    }?.takeIf { it in 1..9 }

private fun previousMove(move: Int, totalMoves: Int) = max(0, min(move, totalMoves) - 1)
private fun nextMove(move: Int, totalMoves: Int) = if (move >= totalMoves - 1) Int.MAX_VALUE else move + 1

@Composable
private fun PlayerTimer(clock: PlayerClock?, current: Boolean) {
    val timer = clock?.rememberRemainingTime()?.coerceAtLeast(Duration.ZERO) ?: return
    val decimalDisplay by SettingsKey.TimerDecimalDisplay.collectAsState()
    Div({
        classes("shrink-0", "font-extrabold", "text-lg", "leading-none", "tabular-nums")
        when {
            current && timer < 10.seconds -> classes("text-rose-200")
            current -> classes("text-emerald-200")
            else -> classes("text-slate-200")
        }
    }) {
        val showTenths = when (decimalDisplay) {
            TimerDecimalDisplayMode.Always -> true
            TimerDecimalDisplayMode.Never -> false
            TimerDecimalDisplayMode.Below10Seconds -> timer < 10.seconds
        }
        Text(timer.formatTimer(showTenths))
    }
}

private fun Duration.formatTimer(showTenths: Boolean): String {
    val totalTenths = if (showTenths) {
        inWholeMilliseconds / 100
    } else {
        inWholeSeconds * 10
    }
    val minutes = totalTenths / 600
    val seconds = totalTenths / 10 % 60
    val secondsText = seconds.toString().padStart(2, '0')

    if (!showTenths) return "$minutes:$secondsText"

    val time = "$secondsText.${totalTenths % 10}"
    return if (minutes > 0) "$minutes:$time" else time
}

@Composable
internal fun TurnIndicator(
    game: Game,
    currentPlayer: Player?,
    placementsRemaining: Int,
    move: Int,
    viewerPlayerId: PlayerId?,
) {
    Div({ classes("pointer-events-none", "absolute", "top-3", "left-3", "right-3", "mx-auto", "max-w-xl") }) {
        when (val mode = game.gameOptions.mode) {
            is GameMode.Tournament -> TournamentInfoCard(mode.tournament, game.players)
            is GameMode.Rated -> RatedInfoCard(game)
            is GameMode.Testing -> TestingInfoCard()
            is GameMode.Casual -> Unit
        }

        Div({ classes("grid", "grid-cols-2", "items-start", "gap-2", "sm:gap-3") }) {
            game.players.forEach { player ->
                PlayerTurnCard(game, player, currentPlayer, placementsRemaining, move, player.id == viewerPlayerId)
            }
        }
    }
}

@Composable
private fun PlayerTurnCard(game: Game, player: Player, currentPlayer: Player?, placementsRemaining: Int, move: Int, isYou: Boolean) {
    val theme by rememberTheme()
    val current = player === currentPlayer
    val clock = rememberPlayerClock(game, move, player)
    Div({ classes("flex", "min-w-0", "flex-col", "gap-1.5") }) {
        Div({
            classes(
                "flex", "min-w-0", "items-center", "gap-2", "rounded-xl", "border-2", "px-2.5", "py-1.5",
                "bg-slate-800/90", "transition-colors",
            )
            when {
                current -> classes("border-emerald-400/50")
                currentPlayer == null && player === game.result?.winner -> {
                    style { borderColor(theme.playerColor(player.color).withAlpha(128).css) }
                }
                else -> classes("border-white/10")
            }
        }) {
            Div({
                classes("shrink-0")
                if (clock != null) classes("@max-[28rem]/board:hidden")
            }) {
                SessionPlayerIcon(player, "size-6", compact = true)
            }
            PlayerName(player.gamePlayer, colorAfter = true) {
                classes("min-w-0", "flex-1", "text-xs", "font-semibold", "sm:text-sm")
                if (current) classes("text-slate-100")
            }
            if (isYou) PlayerYouBadge()
            PlayerTimer(clock, current)
        }
        Div({ classes("h-1.5") }) {
            if (current) PlacementsRemainingIndicator(player.color, placementsRemaining)
        }
    }
}

@Composable
private fun TestingInfoCard() {
    HudInfoCard(
        header = { HudInfoTitle("bg-violet-400", "text-violet-300", "Testing game") },
    ) {
        Span({ classes("text-xs", "font-medium", "text-neutral-300") }) {
            Text("This game does not affect statistics.")
        }
    }
}

@Composable
private fun RatedInfoCard(game: Game) {
    HudInfoCard(
        header = {
            HudInfoTitle("bg-amber-300", "text-amber-200", "Rated match")
            Span({ classes("shrink-0", "text-[10px]", "font-semibold", "uppercase", "tracking-wider", "text-slate-500") }) {
                Text("ELO")
            }
        },
    ) {
        Div({ classes("grid", "grid-cols-2", "gap-2") }) {
            game.players.forEach { player ->
                HudPlayerRow(player) {
                    RatedPlayerElo(player)
                }
            }
        }
    }
}

@Composable
private fun TournamentInfoCard(tournament: TournamentMatchSnapshot, players: List<Player>) {
    HudInfoCard(
        header = {
            Div({ classes("min-w-0") }) {
                HudInfoTitle("bg-sky-300", "text-sky-200", "Tournament")
                Span({ classes("mt-0.5", "block", "truncate", "text-xs", "font-semibold", "text-slate-200") }) {
                    Text(tournament.tournament.info.name)
                }
            }
            Span({
                classes(
                    "shrink-0", "text-xs", "font-semibold", "tabular-nums", "text-slate-400",
                )
            }) {
                Text("Game ${tournament.matchInfo.currentGameNumber}/${tournament.matchInfo.bestOf}")
            }
        },
    ) {
        Div({ classes("grid", "grid-cols-2", "gap-2") }) {
            players.forEach { player ->
                HudPlayerRow(player) {
                    Span({ classes("shrink-0", "tabular-nums") }) {
                        Span({
                            classes("text-sm", "font-extrabold")
                            classes(if ((player.tournamentMatchWins ?: 0) == tournament.matchInfo.requiredWins - 1) {
                                "text-emerald-300"
                            } else {
                                "text-slate-300"
                            })
                        }) {
                            Text("${player.tournamentMatchWins ?: 0}")
                        }
                        Span({ classes("font-semibold", "text-slate-400", "text-xs") }) {
                            Text("/${tournament.matchInfo.requiredWins}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudInfoCard(header: @Composable () -> Unit, content: @Composable () -> Unit) {
    var collapsed by remember { mutableStateOf(false) }
    val appLayout = rememberAppLayout()

    LaunchedEffect(appLayout.fullscreen) {
        if (appLayout.fullscreen) collapsed = true
    }

    Div({
        classes(
            "pointer-events-auto", "mb-2", "overflow-hidden", "rounded-xl", "border", "border-white/10", "bg-slate-800/90",
        )
    }) {
        Button({
            classes(
                "flex", "w-full", "cursor-pointer", "items-center", "gap-3", "border-0", "bg-transparent",
                "px-2.5", "py-1.5", "text-left", "text-inherit", "transition-colors", "hover:bg-white/5",
            )
            attr("aria-expanded", (!collapsed).toString())
            attr("aria-label", if (collapsed) "Expand session information" else "Collapse session information")
            onClick { collapsed = !collapsed }
        }) {
            Div({ classes("flex", "min-w-0", "flex-1", "items-center", "justify-between", "gap-3") }) {
                header()
            }
            LucideChevronDown(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0", "text-slate-400", "transition-transform", "duration-200")
                if (collapsed) classes("-rotate-90")
            })
        }
        Div({
            classes("grid", "transition-[grid-template-rows,opacity]", "duration-200")
            if (collapsed) {
                classes("grid-rows-[0fr]", "opacity-0")
            } else {
                classes("grid-rows-[1fr]", "opacity-100")
            }
        }) {
            Div({ classes("min-h-0", "overflow-hidden") }) {
                Div({ classes("border-t", "border-white/10", "bg-slate-900/20", "px-2.5", "py-2") }) { content() }
            }
        }
    }
}

@Composable
private fun HudInfoTitle(dotColor: String, textColor: String, title: String) {
    Div({ classes("flex", "min-w-0", "items-center", "gap-2") }) {
        Span({ classes("size-1.5", "shrink-0", "rounded-full", dotColor) })
        Span({ classes("truncate", "text-[10px]", "font-bold", "uppercase", "tracking-[0.16em]", textColor) }) {
            Text(title)
        }
    }
}

@Composable
private fun HudPlayerRow(player: Player, content: @Composable () -> Unit) {
    Div({
        classes(
            "flex", "min-w-0", "items-center", "justify-between", "gap-2", "rounded-lg", "border",
            "border-white/5", "bg-slate-900/35", "px-2", "py-1.5",
        )
    }) {
        PlayerName(player.gamePlayer) {
            classes("min-w-0", "flex-1", "text-xs", "font-semibold", "text-slate-300", "sm:text-sm")
        }
        content()
    }
}

@Composable
private fun RatedPlayerElo(player: Player) {
    val elo = player.elo ?: return

    Span({ classes("shrink-0", "text-xs", "font-semibold", "tabular-nums", "text-slate-300") }) {
        Text("$elo")
        when (player) {
            is GameSessionPlayer -> player.ratingAdjustment?.let {
                RatingChange(it.eloGain)
                Span({ classes("mx-0.5", "text-slate-600") }) { Text("/") }
                RatingChange(it.eloLoss)
            }
            is FinishedGamePlayer -> RatingChange(player.eloChange)
            else -> Unit
        }
    }
}

@Composable
private fun RatingChange(value: Int?) {
    value ?: return
    Span({ classes("ml-1", if (value >= 0) "text-emerald-300" else "text-rose-300") }) {
        Text(if (value > 0) "+$value" else "$value")
    }
}

data class GamePlayer(val displayName: String, val color: CellOwner)
val Player.gamePlayer get() = GamePlayer(profile.displayName, color)

@Composable
fun PlayerName(
    player: GamePlayer,
    colorAfter: Boolean = false,
    attrs: AttrBuilderContext<HTMLSpanElement>? = null,
) {
    val theme by rememberTheme()
    Span({
        classes("inline-flex", "gap-1.5", "flex-nowrap", "items-center", "text-slate-300")
        if (colorAfter) classes("flex-row-reverse", "justify-end")
        attrs?.invoke(this)
    }) {
        Div({
            classes("rounded-full", "size-2", "shrink-0")
            style { backgroundColor(theme.playerCssColor(player.color)) }
        })
        Span({ classes("min-w-0", "max-w-52", "truncate") }) {
            Text(player.displayName)
        }
    }
}

@Composable
private fun PlacementsRemainingIndicator(color: CellOwner, remaining: Int) {
    val theme by rememberTheme()
    Div({ classes("flex", "gap-1", "flex-row-reverse", "mx-auto", "justify-center") }) {
        repeat(DEFAULT_MOVES_PER_TURN) {
            Div({
                classes("rounded-full", "w-6", "h-1.5")
                if (it < remaining) {
                    style { backgroundColor(theme.playerCssColor(color)) }
                } else {
                    classes("bg-slate-500")
                }
            })
        }
    }
}
