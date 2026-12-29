package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideAward
import com.varabyte.kobweb.silk.components.icons.lucide.LucideBan
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCheck
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import com.varabyte.kobweb.silk.components.icons.lucide.LucideClock
import com.varabyte.kobweb.silk.components.icons.lucide.LucideFlag
import com.varabyte.kobweb.silk.components.icons.lucide.LucideHandshake
import com.varabyte.kobweb.silk.components.icons.lucide.LucideOctagonX
import com.varabyte.kobweb.silk.components.icons.lucide.LucideWifiOff
import de.mineking.hexo.game.model.game.FinishedGamePlayer
import de.mineking.hexo.game.model.game.Game
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.game.model.session.RatingAdjustment
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.web.components.cards.Card
import de.mineking.hexo.web.components.cards.SubCard
import de.mineking.hexo.web.formatCompact
import kotlinx.browser.window
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

private val springTransition = listOf(
    "duration-300",
    "ease-[cubic-bezier(0.34,1.56,0.64,1)]",
)

private val expandPositionTransition = listOf(
    "duration-300",
    "ease-[cubic-bezier(0.34,1.36,0.64,1)]",
)

private val collapsePositionTransition = listOf(
    "duration-300",
    "ease-[cubic-bezier(0.2,1.20,0.38,1)]",
)

@Composable
fun SessionFinishedOverlay(session: GameSession, state: SessionState.Detailed.Finished, viewerPlayerId: PlayerId?) {
    FinishedGameOverlay(
        game = session.game,
        viewerPlayerId = viewerPlayerId,
        result = state.result,
        rematchAcceptedPlayers = state.rematchAcceptedPlayers,
        rematchState = state as? JoinedSessionState.Game.Finished,
    )
}

@Composable
fun FinishedGameOverlay(
    game: Game,
    viewerPlayerId: PlayerId?,
    result: GameResult = requireNotNull(game.result),
    rematchAcceptedPlayers: List<Player> = emptyList(),
    rematchState: JoinedSessionState.Game.Finished? = null,
) {
    var collapsed by remember(game.id) { mutableStateOf(false) }
    val outcome = result.outcomeFor(viewerPlayerId)

    Card({
        classes(
            "fixed", "bottom-2", "left-1/2", "z-50", "w-[calc(100%-1rem)]", "-translate-x-1/2", "overflow-hidden",
            "flex", "flex-col", "transition-all", "sm:bottom-5", "sm:w-[calc(100%-3rem)]",
            "bg-slate-950/94!", "backdrop-blur-md", "border",
            "shadow-2xl", "shadow-black/45", "ring-1",
        )
        when (outcome.won) {
            true -> classes("border-emerald-400/50!", "ring-emerald-400/15")
            false -> classes("border-rose-400/50!", "ring-rose-400/15")
            null -> classes("border-slate-700/80!", "ring-white/5")
        }

        if (collapsed) {
            classes("max-w-xl", "translate-y-0", "scale-100")
            classes(collapsePositionTransition)
        } else {
            classes("max-w-4xl", "max-h-[82dvh]", "translate-y-[calc(50%-50dvh+1rem)]", "scale-100")
            classes(expandPositionTransition)
        }
    }) {
        SessionFinishedOverlayHeader(
            collapsed = collapsed,
            result = result,
            outcome = outcome,
            onExpandCollapse = { collapsed = !collapsed },
        )
        SessionFinishedOverlayBody(collapsed, game, result, rematchAcceptedPlayers, rematchState, viewerPlayerId, outcome)
    }
}

private data class FinishedGameOutcome(val title: String, val color: String = "text-slate-100", val won: Boolean? = null) {
    fun accentColor(reason: GameFinishReason): String = if (won == null) reason.accentColor else color
}

private fun GameResult.outcomeFor(viewerPlayerId: PlayerId?): FinishedGameOutcome {
    val winner = winner
    return when {
        winner == null -> FinishedGameOutcome(when (reason) {
            is GameFinishReason.Aborted -> "Game aborted"
            GameFinishReason.Terminated -> "Game terminated"
            GameFinishReason.Abandoned -> "Game abandoned"
            else -> "Game drawn"
        })
        viewerPlayerId == null -> FinishedGameOutcome("${winner.profile.displayName} wins")
        viewerPlayerId == winner.id -> FinishedGameOutcome("You won", "text-emerald-200", won = true)
        else -> FinishedGameOutcome("You lost", "text-rose-200", won = false)
    }
}

@Composable
private fun SessionFinishedOverlayHeader(
    collapsed: Boolean,
    result: GameResult,
    outcome: FinishedGameOutcome,
    onExpandCollapse: () -> Unit,
) {
    Button({
        classes(springTransition)
        classes(
            "group", "relative", "flex", "w-full", "shrink-0", "items-center", "justify-between", "gap-4", "transition-all",
            "cursor-pointer", "select-none", "border-0", "bg-transparent", "text-slate-200", "hover:text-slate-50",
        )
        attr("aria-expanded", (!collapsed).toString())
        attr("aria-label", if (collapsed) "Expand finished session overlay" else "Collapse finished session overlay")
        onClick { onExpandCollapse() }

        if (collapsed) {
            classes("px-3", "py-2")
        } else {
            classes("px-4", "pb-0", "pt-4", "sm:px-5", "sm:pt-5")
        }
    }) {
        if (collapsed) CollapsedFinishedTitle(result, outcome) else ExpandedFinishedTitle(result, outcome)

        LucideChevronDown(Modifier.ariaHidden().attrsModifier {
            classes(
                "size-5", "shrink-0", "rounded-md", "p-1", "box-content", "text-slate-400",
                "transition-all", "group-hover:text-slate-100",
            )
            classes(springTransition)
            if (collapsed) {
                classes("mr-0.5", "self-center", "rotate-180")
            } else {
                classes("absolute", "right-4", "top-4", "sm:right-5", "sm:top-5")
            }
        })
    }
}

@Composable
private fun CollapsedFinishedTitle(result: GameResult, outcome: FinishedGameOutcome) {
    Div({ classes("min-w-0", "flex", "items-center", "gap-3", "text-left") }) {
        Div({
            classes("grid", "size-9", "shrink-0", "place-items-center", "rounded-lg", "border")
            classes("border-current/30", "bg-current/10", outcome.accentColor(result.reason))
        }) {
            FinishedReasonIcon(result.reason)
        }
        Div({ classes("min-w-0") }) {
            Span({ classes("block", "truncate", "font-bold", outcome.color) }) {
                Text(outcome.title)
            }
            Span({ classes("block", "truncate", "text-xs", "text-slate-500") }) {
                Text(result.reason.label)
            }
        }
    }
}

@Composable
private fun FinishedReasonIcon(reason: GameFinishReason) {
    val modifier = Modifier.ariaHidden().attrsModifier {
        classes("size-5")
    }
    when (reason) {
        is GameFinishReason.Regular -> LucideAward(modifier)
        is GameFinishReason.Timeout -> LucideClock(modifier)
        is GameFinishReason.Surrender -> LucideFlag(modifier)
        is GameFinishReason.Disconnect -> LucideWifiOff(modifier)
        GameFinishReason.Abandoned -> LucideWifiOff(modifier)
        is GameFinishReason.DrawAgreement -> LucideHandshake(modifier)
        is GameFinishReason.Terminated -> LucideBan(modifier)
        is GameFinishReason.Aborted -> LucideOctagonX(modifier)
    }
}

@Composable
private fun ExpandedFinishedTitle(result: GameResult, outcome: FinishedGameOutcome) {
    Div({ classes("min-w-0", "pr-10", "text-left") }) {
        Div({ classes("mb-2", "flex", "items-center", "gap-2", outcome.accentColor(result.reason)) }) {
            Span({ classes("size-2", "rounded-full", "bg-current") })
            Span({
                classes(
                    "text-xs", "font-bold", "tracking-widest",
                    "uppercase",
                )
            }) {
                Text("Match complete")
            }
        }
        Span({ classes("block", "truncate", "text-2xl", "font-extrabold", outcome.color, "sm:text-3xl") }) {
            Text(outcome.title)
        }
        Span({ classes("mt-1.5", "block", "text-sm", "font-medium", "text-slate-500") }) {
            Text("${result.reason.label} · ${result.duration.formatCompact()}")
        }
    }
}

@Composable
private fun SessionFinishedOverlayBody(
    collapsed: Boolean,
    game: Game,
    result: GameResult,
    rematchAcceptedPlayers: List<Player>,
    rematchState: JoinedSessionState.Game.Finished?,
    viewerPlayerId: PlayerId?,
    outcome: FinishedGameOutcome,
) {
    Div({
        classes("grid", "min-h-0", "transition-all")
        classes(springTransition)

        if (collapsed) {
            classes("grid-rows-[0fr]", "flex-none", "opacity-0")
        } else {
            classes("grid-rows-[minmax(0,1fr)]", "flex-1", "opacity-100", "px-4", "pb-4", "pt-4", "sm:px-5", "sm:pb-5")
        }
    }) {
        Div({ classes("min-h-0", "overflow-y-auto", "overscroll-contain", "pr-1") }) {
            Div({ classes("grid", "gap-4") }) {
                SubCard({ classes("overflow-hidden") }) {
                    Div({ classes("p-4", "sm:p-5") }) {
                        SessionSectionLabel("Final standings")
                        Div({ classes("mt-3") }) {
                            SessionFinishedMatchup(game, result, rematchAcceptedPlayers, viewerPlayerId)
                        }
                    }
                    SessionFinishedResultSummary(game, result, outcome)
                }

                GameAnalysisButton(game)

                if (rematchState != null) RematchButton(game, rematchState, viewerPlayerId)

                val mode = game.gameOptions.mode
                if (mode is GameMode.Tournament) {
                    TournamentSummary(mode.tournament, game.players) { player ->
                        player.tournamentMatchWins?.let { if (player == result.winner) it + 1 else it } ?: 0
                    }
                }
            }
        }
    }
}

@Composable
private fun GameAnalysisButton(game: Game) {
    Button({
        classes(
            "group", "flex", "w-full", "items-center", "justify-between", "gap-4", "rounded-xl", "border",
            "border-amber-400/30", "bg-slate-900/70", "px-4", "py-3", "text-left", "transition-colors",
            "cursor-pointer", "hover:border-amber-300/40", "hover:bg-amber-400/5",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-amber-400/70",
        )
        attr("aria-label", "Analyze game with BlueShrimp (opens in a new tab)")
        onClick { window.open(gameAnalysisUrl(game), "_blank", "noopener,noreferrer") }
    }) {
        Div({ classes("min-w-0") }) {
            Span({ classes("block", "text-sm", "font-bold", "text-slate-100") }) {
                Text("Analyze game")
            }
            Span({ classes("mt-0.5", "block", "text-xs", "font-medium", "text-amber-300") }) {
                Text("Powered by BlueShrimp · Opens in a new tab")
            }
        }
        Span({
            classes(
                "shrink-0", "text-lg", "leading-none", "text-amber-300", "transition-transform",
                "group-hover:-translate-y-0.5", "group-hover:translate-x-0.5",
            )
            attr("aria-hidden", "true")
        }) {
            Text("↗")
        }
    }
}

private fun gameAnalysisUrl(game: Game) =
    "https://hexo.blueshrimp.uk/#analysis?m=${game.position.moves.joinToString(";") { "${it.coordinate.q},${it.coordinate.r}" }}"

@Composable
private fun RematchButton(game: Game, state: JoinedSessionState.Game.Finished, viewerPlayerId: PlayerId?) {
    SessionConfirmationButton(
        key = game.id,
        confirmed = state.rematchAcceptedPlayers.any { it.id == viewerPlayerId },
        label = "Rematch",
        pendingLabel = "Accepting rematch…",
        confirmedLabel = "Rematch accepted · Waiting for opponent",
        errorLabel = "Could not accept the rematch. Please try again.",
        icon = { LucideCheck(Modifier.ariaHidden().attrsModifier { classes("size-4", "shrink-0") }) },
        confirm = { state.acceptRematch() },
    )
}

@Composable
private fun SessionFinishedMatchup(
    game: Game,
    result: GameResult,
    rematchAcceptedPlayers: List<Player>,
    viewerPlayerId: PlayerId?,
) {
    Div({ classes("grid", "items-stretch", "gap-3", "sm:grid-cols-[minmax(0,1fr)_48px_minmax(0,1fr)]") }) {
        game.players.forEachIndexed { index, player ->
            if (index > 0) {
                Div({ classes("hidden", "sm:flex", "items-center", "justify-center") }) {
                    Span({ classes("text-xs", "font-bold", "text-slate-600", "uppercase") }) { Text("vs") }
                }
            }
            SessionPlayerCard(
                player = player,
                isYou = player.id == viewerPlayerId,
                readyLabel = if (rematchAcceptedPlayers.any { it.id == player.id }) "Ready for rematch" else null,
                winner = player == result.winner,
                eloAdjustment = if (game.gameOptions.mode is GameMode.Rated) player.eloAdjustment(result.winner) else null,
            )
        }
    }
}

@Composable
private fun SessionFinishedResultSummary(game: Game, result: GameResult, outcome: FinishedGameOutcome) {
    Div({
        classes(
            "grid", "border-t", "border-slate-800", "bg-slate-950/25",
            "divide-y", "divide-slate-700/70", "sm:grid-cols-3", "sm:divide-x", "sm:divide-y-0",
        )
    }) {
        SessionMetric("Result", outcome.accentColor(result.reason)) {
            Span({ classes("inline-flex", "items-center", "gap-2") }) {
                Span({
                    classes("inline-flex", "shrink-0")
                    attr("aria-hidden", "true")
                }) {
                    FinishedReasonIcon(result.reason)
                }
                Text(result.reason.label)
            }
        }
        SessionMetric("Duration") { Text(result.duration.formatCompact()) }
        SessionMetric("Moves played") { Text(game.moveCount.toString()) }
    }
}

private fun Player.eloAdjustment(winner: Player?) = when (this) {
    is FinishedGamePlayer -> eloChange
    is GameSessionPlayer -> ratingAdjustment?.let { eloAdjustment(winner, it) }
    else -> null
}

private fun GameSessionPlayer.eloAdjustment(
    winner: Player?,
    ratingAdjustment: RatingAdjustment,
) = when (winner) {
    this -> ratingAdjustment.eloGain
    null -> 0
    else -> ratingAdjustment.eloLoss
}

private val GameFinishReason.label get() = when (this) {
    is GameFinishReason.Regular -> "$length in a Row"
    is GameFinishReason.Timeout -> "Timeout"
    is GameFinishReason.Surrender -> "Surrender"
    is GameFinishReason.Disconnect -> "Disconnect"
    GameFinishReason.Abandoned -> "Abandoned"
    is GameFinishReason.DrawAgreement -> "Draw agreed"
    is GameFinishReason.Terminated -> "Terminated"
    is GameFinishReason.Aborted -> "Aborted by ${abortingPlayer.profile.displayName}"
}

private val GameFinishReason.accentColor get() = when (this) {
    is GameFinishReason.Regular, GameFinishReason.Timeout -> "text-emerald-300"
    is GameFinishReason.Surrender -> "text-emerald-300"
    is GameFinishReason.Disconnect, GameFinishReason.Abandoned -> "text-rose-400"
    is GameFinishReason.DrawAgreement -> "text-[#ec6fb1]"
    is GameFinishReason.Terminated -> "text-slate-400"
    is GameFinishReason.Aborted -> "text-orange-300"
}
