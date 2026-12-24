package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.silk.components.icons.lucide.LucideArrowRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideClock
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.session.JoinedSessionSnapshot
import de.mineking.hexo.game.model.session.SessionRepository
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.hasStarted
import de.mineking.hexo.web.components.Badge
import de.mineking.hexo.web.components.CardLoadingState
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.DataProviderIndicator
import de.mineking.hexo.web.components.GameTypeBadge
import de.mineking.hexo.web.components.cards.Card
import de.mineking.hexo.web.components.cards.CardHeader
import de.mineking.hexo.web.components.cards.EmptyStateCard
import de.mineking.hexo.web.components.lists.ListPanel
import de.mineking.hexo.web.components.lists.RatedFilter
import de.mineking.hexo.web.components.lists.RatedFilterControl
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.components.solidButtonClasses
import de.mineking.hexo.web.format
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.map
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberHmdRepositories
import de.mineking.hexo.web.rememberQueryParameter
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H2
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@InitRoute
fun initLobbyListPage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.SessionList))
}

@Page
@Composable
fun LobbyListPage() {
    val client = rememberEffectiveRepositories()
    var filter by rememberQueryParameter("rated").map(
        transform = { RatedFilter.fromQuery(it) },
        transformBack = { it.queryValue },
    )

    Div({
        classes(
            "mx-auto", "flex", "min-h-0", "w-full", "flex-1", "flex-col", "gap-6", "overflow-y-auto", "pb-4",
            "xl:h-full", "xl:grid", "xl:grid-rows-1", "xl:grid-cols-[minmax(0,0.95fr)_minmax(0,1.05fr)]", "xl:overflow-hidden",
        )
    }) {
        Div({
            classes(
                "mx-auto", "flex", "h-max", "min-h-0", "min-w-0", "w-full", "max-w-5xl", "shrink-0", "flex-col", "gap-4",
                "xl:max-h-full", "xl:overflow-y-auto", "xl:pr-2",
            )
        }) {
            LobbyCreateCard(rememberHmdRepositories()?.sessionRepository)
        }

        Div({ classes("mx-auto", "flex", "h-max", "min-h-0", "min-w-0", "w-full", "max-w-5xl", "shrink-0", "flex-col", "xl:h-full") }) {
            if (client == null) {
                LoadingState(filter)
            } else {
                LobbyList(client.sessionRepository, filter) { filter = it }
            }
        }
    }
}

@Composable
private fun LoadingState(filter: RatedFilter) {
    LobbyListCard(expanded = false) {
        LobbyListHeader(sessionCount = null, filter = filter, onFilterChange = {})
        CardLoadingState("Connecting to lobby service")
    }
}

@Composable
private fun LobbyList(
    sessionRepository: SessionRepository,
    filter: RatedFilter,
    onFilterChange: (RatedFilter) -> Unit,
) {
    val sessions by sessionRepository.sessions.collectAsState()
    val sortedLobbies = sessions
        .filter { filter.rated == null || (it.gameOptions.mode is GameMode.Rated) == filter.rated }

    LobbyListCard(expanded = sortedLobbies.isNotEmpty()) {
        LobbyListHeader(sortedLobbies.size, filter, onFilterChange)

        if (sortedLobbies.isEmpty()) {
            EmptyLobbyState(filter)
        } else {
            ListPanel(
                items = sortedLobbies,
                itemKey = { it.id },
                attrs = { classes("pr-2", "xl:min-h-0", "xl:flex-1") },
            ) { lobby ->
                LobbyRow(lobby)
            }
        }
    }
}

@Composable
private fun LobbyListCard(expanded: Boolean, content: @Composable () -> Unit) {
    Card({
        classes("flex", "min-h-0", "w-full", "flex-col", "gap-4", "overflow-hidden", "p-4")
        if (expanded) classes("xl:flex-1", "xl:h-full") else classes("shrink-0")
    }) {
        content()
    }
}

@Composable
private fun LobbyListHeader(sessionCount: Int?, filter: RatedFilter, onFilterChange: (RatedFilter) -> Unit) {
    Div({ classes("flex", "shrink-0", "flex-wrap", "items-center", "justify-between", "gap-3") }) {
        CardHeader(
            title = "Live sessions",
            supportingText = "Watch public games as they happen",
            iconAttrs = { classes("border-emerald-400/25", "bg-emerald-400/10", "text-emerald-300") },
        ) {
            LucideEye(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }
        Div({ classes("flex", "w-full", "flex-wrap", "items-center", "justify-between", "gap-2", "sm:w-auto") }) {
            if (sessionCount != null) {
                Span({
                    classes(
                        "shrink-0", "rounded-full", "border", "border-slate-700/70", "bg-slate-950/50",
                        "px-3", "py-1.5", "text-xs", "text-slate-500",
                    )
                }) {
                    Span({ classes("mr-1", "font-bold", "text-slate-300") }) {
                        Text("$sessionCount")
                    }
                    Span {
                        Text(if (sessionCount == 1) "session" else "sessions")
                    }
                }
            }
            RatedFilterControl(filter, enabled = sessionCount != null, onChange = onFilterChange)
        }
    }
}

@Composable
private fun EmptyLobbyState(filter: RatedFilter) {
    val title = if (filter == RatedFilter.All) "No open lobbies" else "No ${filter.label.lowercase()} sessions"
    val description = if (filter == RatedFilter.All) {
        "There are no public lobbies right now. The sandbox is still available for position analysis."
    } else {
        "There are no open ${filter.label.lowercase()} sessions right now. Try another filter."
    }
    EmptyStateCard(title, description)
}

@Composable
private fun LobbyRow(lobby: SessionSnapshot) {
    val isPlayer = lobby is JoinedSessionSnapshot
    Div({
        classes(
            "grid", "gap-4", "p-4", "md:grid-cols-[minmax(0,1fr)_auto]", "md:items-center",
        )
    }) {
        Div({ classes("flex", "min-w-0", "flex-col", "gap-2.5") }) {
            Div({ classes("min-w-0") }) {
                LobbyPlayers(lobby.players)
                Div({ classes("mt-0.5", "flex", "min-w-0", "items-center", "gap-1.5", "text-xs", "text-slate-600") }) {
                    Span { Text("Session") }
                    Span { Text("·") }
                    Span({ classes("truncate", "font-mono") }) { Text(lobby.id.value) }
                }
            }

            Div({ classes("flex", "flex-wrap", "items-center", "gap-2") }) {
                StatusBadge(lobby)
                GameTypeBadge(lobby.gameOptions)
                TimeControlBadge(lobby.gameOptions.timeControl)
            }
        }

        Div({ classes("flex", "w-full", "min-w-0", "items-center", "justify-between", "gap-3", "md:w-full", "md:justify-end") }) {
            lobby.provider?.let { DataProviderIndicator(it) }
            Anchor(AppRoute.Session(lobby.id), {
                classes(
                    "group", "inline-flex", "w-full", "min-w-0", "flex-1", "shrink-0", "items-center", "justify-center", "gap-2",
                    "rounded-lg", "px-4", "py-2", "text-sm", "font-semibold", "transition", "focus:outline-none",
                    "focus-visible:ring-2", "md:w-40", "md:flex-none",
                )
                if (isPlayer) {
                    solidButtonClasses(Color.Yellow, enabled = true)
                } else {
                    classes(
                        "border", "border-slate-700", "bg-slate-800/70", "text-slate-300", "hover:border-slate-600",
                        "hover:bg-slate-700/70", "hover:text-slate-100", "focus-visible:ring-emerald-400/60",
                    )
                }
            }) {
                Text(if (isPlayer) "Rejoin" else "Watch session")
                LucideArrowRight(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "shrink-0", "transition-transform", "group-hover:translate-x-0.5")
                })
            }
        }
    }
}

@Composable
private fun LobbyPlayers(players: List<Player>) {
    H2({ classes("flex", "flex-wrap", "items-baseline", "gap-x-2", "gap-y-0.5", "text-slate-100") }) {
        players.forEachIndexed { index, player ->
            if (index > 0) {
                Span({ classes("text-[10px]", "font-bold", "uppercase", "tracking-wider", "text-slate-600") }) {
                    Text("vs")
                }
            }
            Span({ classes("inline-flex", "min-w-0", "items-baseline", "gap-1.5") }) {
                Span({ classes("truncate", "text-base", "font-semibold") }) { Text(player.profile.displayName) }
                player.elo?.let { elo ->
                    Span({ classes("shrink-0", "text-xs", "font-semibold", "tabular-nums", "text-slate-400") }) {
                        Text("$elo ELO")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(lobby: SessionSnapshot) {
    val isLive = lobby.hasStarted()
    val status = if (isLive) "Live" else "Open"

    Badge(if (isLive) Color.Sky else Color.Emerald, {
        classes("font-semibold")
    }) {
        Span({
            classes("size-1.5", "rounded-full", "bg-current")
            if (isLive) classes("animate-pulse")
            attr("aria-hidden", "true")
        })
        Text(status)
    }
}

@Composable
private fun TimeControlBadge(timeControl: TimeControl) {
    Badge {
        LucideClock(Modifier.ariaHidden().attrsModifier {
            classes("h-4", "w-4", "fill-none", "stroke-current")
        })
        Text(timeControl.format())
    }
}
