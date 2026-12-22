package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.role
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
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.game.model.session.RatingAdjustment
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.web.board.PlayerName
import de.mineking.hexo.web.board.gamePlayer
import de.mineking.hexo.web.components.Card
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.EloBadge
import de.mineking.hexo.web.components.PlayerYouBadge
import de.mineking.hexo.web.components.SubCard
import de.mineking.hexo.web.components.SubCardVariant
import de.mineking.hexo.web.components.solidButtonClasses
import de.mineking.hexo.web.formatCompact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.time.Duration.Companion.seconds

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
            "transition-all", "sm:bottom-5", "sm:w-[calc(100%-3rem)]",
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
            classes("max-w-4xl", "max-h-[82vh]", "translate-y-[calc(50%-50vh+1rem)]", "scale-100")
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
            "group", "relative", "flex", "w-full", "items-center", "justify-between", "gap-4", "transition-all",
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
        classes("grid", "transition-all")
        classes(springTransition)

        if (collapsed) {
            classes("grid-rows-[0fr]", "opacity-0")
        } else {
            classes("grid-rows-[1fr]", "opacity-100", "px-4", "pb-4", "pt-4", "sm:px-5", "sm:pb-5")
        }
    }) {
        Div({ classes("min-h-0", "overflow-y-auto", "pr-1") }) {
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

                if (rematchState != null) RematchButton(game, rematchState)

                TournamentSummary(game.tournament, game.players) { player ->
                    player.tournamentMatchWins?.let { if (player == result.winner) it + 1 else it } ?: 0
                }
            }
        }
    }
}

@Composable
private fun RematchButton(game: Game, state: JoinedSessionState.Game.Finished) {
    val scope = rememberCoroutineScope()
    var pending by remember(game.id) { mutableStateOf(false) }
    var accepted by remember(game.id) { mutableStateOf(false) }
    var error by remember(game.id) { mutableStateOf(false) }

    Div({ classes("flex", "flex-col", "items-center", "gap-2") }) {
        Button({
            classes(
                "w-full", "rounded-xl", "border", "px-4", "py-3", "text-sm", "font-bold", "transition-colors",
            )
            solidButtonClasses(Color.Sky, !pending && !accepted)
            if (pending || accepted) disabled()
            onClick {
                if (pending || accepted) return@onClick
                pending = true
                error = false
                scope.launch {
                    try {
                        when (withTimeout(15.seconds) { state.acceptRematch() }) {
                            is Result.Success -> accepted = true
                            is Result.Error -> error = true
                        }
                    } catch (_: TimeoutCancellationException) {
                        error = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        pending = false
                    }
                }
            }
        }) {
            Text(when {
                accepted -> "Rematch accepted · Waiting for opponent"
                pending -> "Accepting rematch…"
                else -> "Rematch"
            })
        }
        if (error) {
            Span({
                classes("text-xs", "text-rose-300")
                role("alert")
            }) {
                Text("Could not accept the rematch. Please try again.")
            }
        }
    }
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
            SessionFinishedPlayerCard(player, game, result, player in rematchAcceptedPlayers, player.id == viewerPlayerId)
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

@Composable
private fun SessionFinishedPlayerCard(
    player: Player,
    game: Game,
    result: GameResult,
    rematchAccepted: Boolean,
    isYou: Boolean,
) {
    val winner = result.winner

    SubCard({
        classes(
            "relative", "flex", "h-32", "w-full", "min-w-0", "items-center", "justify-center", "overflow-hidden",
            "rounded-xl", "px-6", "py-4", "text-center", "transition",
        )
    }, if (winner == player) SubCardVariant.Highlighted else SubCardVariant.Deep) {
        if (rematchAccepted) {
            Span({
                classes(
                    "absolute", "right-3", "top-3", "inline-flex", "items-center", "gap-1.5",
                    "text-xs", "font-medium", "text-sky-300",
                )
                attr("aria-label", "Ready for rematch")
            }) {
                LucideCheck(Modifier.ariaHidden().attrsModifier { classes("size-3.5") })
                Text("Ready")
            }
        }
        SessionFinishedPlayerHeader(result, player, game.options.rated, isYou)
    }
}

@Composable
private fun SessionFinishedPlayerHeader(result: GameResult, player: Player, rated: Boolean, isYou: Boolean) {
    val eloAdjustment = if (rated) player.eloAdjustment(result.winner) else null

    Div({ classes("flex", "flex-col", "items-center", "justify-center", "gap-2") }) {
        SessionPlayerIcon(player, "size-14")

        Div({ classes("flex", "min-w-0", "max-w-full", "flex-col", "items-center", "justify-center", "gap-1") }) {
            Div({ classes("flex", "min-w-0", "max-w-full", "items-center", "justify-center", "gap-1.5") }) {
                PlayerName(player.gamePlayer) {
                    when {
                        player == result.winner -> classes("text-emerald-200")
                        else -> classes("text-slate-100")
                    }
                }
                if (isYou) PlayerYouBadge()
            }
            player.elo?.let { EloBadge(it, eloAdjustment) }
        }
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
    is GameFinishReason.DrawAgreement -> "text-amber-300"
    is GameFinishReason.Terminated -> "text-slate-400"
    is GameFinishReason.Aborted -> "text-orange-300"
}
