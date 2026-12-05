package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideArrowRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideClock
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEyeOff
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.AlreadyJoined
import de.mineking.hexo.game.model.session.JoinableSession
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.NoEmptySeatError
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.web.components.Badge
import de.mineking.hexo.web.components.BadgeSize
import de.mineking.hexo.web.components.Card
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.EloBadge
import de.mineking.hexo.web.components.PlayerYouBadge
import de.mineking.hexo.web.components.SubCard
import de.mineking.hexo.web.components.SubCardVariant
import de.mineking.hexo.web.components.solidButtonClasses
import de.mineking.hexo.web.format
import de.mineking.hexo.web.pages.games.GameTypeBadge
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
fun LobbyOverlay(session: SessionSnapshot, viewerPlayerId: PlayerId?) {
    Div({ classes("flex", "min-h-0", "flex-1", "flex-col", "overflow-y-auto") }) {
        Div({
            classes("relative", "my-auto", "mx-auto", "w-full", "max-w-4xl")
            if (session !is JoinableSession) classes("lobby-border-pulse")
        }) {
            Card({
                classes(
                    "relative", "z-10", "mx-auto", "w-full", "shrink-0", "flex", "flex-col", "gap-5", "border-sky-900/70", "bg-slate-900/95!",
                    "overflow-visible", "bg-linear-to-br!", "from-slate-900!", "via-slate-900!", "to-sky-950/50!",
                    "p-5", "shadow-[0_28px_80px_-24px_rgba(0,0,0,0.8)]",
                    "backdrop-blur-md", "sm:p-6",
                )
            }) {
                LobbyHeader(session)
                StandardLobby(session, viewerPlayerId)
                if (session is JoinableSession) JoinLobbyAction(session)
            }
        }
    }
}

@Composable
private fun JoinLobbyAction(session: JoinableSession) {
    val scope = rememberCoroutineScope()
    var joining by remember(session.id) { mutableStateOf(false) }
    var error by remember(session.id) { mutableStateOf<String?>(null) }
    Div({ classes("flex", "w-full", "flex-col", "gap-2") }) {
        Button({
            classes(
                "group", "inline-flex", "w-full", "items-center", "justify-center", "gap-2", "rounded-xl", "border",
                "px-4", "py-3", "text-sm", "font-bold", "transition-colors",
            )
            solidButtonClasses(Color.Yellow, !joining)
            attr("aria-busy", joining.toString())
            if (joining) disabled()
            onClick {
                if (!joining) {
                    joining = true
                    error = null
                    scope.launch {
                        try {
                            error = joinLobby(session)
                        } finally {
                            joining = false
                        }
                    }
                }
            }
        }) {
            Text(if (joining) "Joining…" else "Join lobby")
            if (!joining) {
                LucideArrowRight(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "transition-transform", "group-hover:translate-x-1", "group-focus-visible:translate-x-1")
                })
            }
        }
        error?.let { message ->
            P({
                classes("text-sm", "text-rose-300")
                attr("role", "alert")
            }) { Text(message) }
        }
    }
}

private suspend fun joinLobby(session: JoinableSession): String? = try {
    when (val state = session.join().first { it !is EntityState.Loading }) {
        is EntityState.Data -> null
        is EntityState.Error -> when (state.error) {
            NoEmptySeatError -> "This session has no empty seats."
            AlreadyJoined -> "You have already joined this session."
            SessionNotFoundError -> "This session is no longer available."
        }
        is EntityState.Failed -> "Could not join the session. Please try again."
        EntityState.Loading -> null
    }
} catch (_: Exception) {
    currentCoroutineContext().ensureActive()
    "Could not join the session. Please try again."
}

@Composable
private fun LobbyHeader(session: SessionSnapshot) {
    Div({ classes("flex", "flex-wrap", "items-start", "justify-between", "gap-4") }) {
        Div({ classes("min-w-0") }) {
            Div({ classes("mb-2", "flex", "items-center", "gap-2") }) {
                Span({ classes("size-2", "animate-pulse", "rounded-full", "bg-emerald-300", "shadow-sm", "shadow-emerald-300/50") })
                Span({ classes("text-xs", "font-bold", "tracking-widest", "text-emerald-300", "uppercase") }) {
                    Text("Lobby open")
                }
            }
            H1({ classes("text-2xl", "font-extrabold", "text-slate-100", "sm:text-3xl") }) {
                Text(if (session.tournament == null) "Waiting for an opponent" else "Preparing tournament game")
            }
            P({ classes("mt-1.5", "max-w-xl", "text-sm", "leading-relaxed", "text-slate-500") }) {
                if (session is JoinedSession) {
                    Text("Joined · Waiting for the other player to connect")
                } else {
                    Text("The game will start automatically as soon as every player is connected.")
                }
            }
        }
    }
}

@Composable
private fun StandardLobby(session: SessionSnapshot, viewerPlayerId: PlayerId?) {
    Div({ classes("grid", "gap-4") }) {
        SubCard({ classes("overflow-hidden") }, SubCardVariant.Inset) {
            Div({ classes("p-4", "sm:p-5") }) {
                SessionSectionLabel("Players")
                Div({
                    classes(
                        "mt-3", "grid", "gap-3",
                        "sm:grid-cols-[minmax(0,1fr)_48px_minmax(0,1fr)]",
                    )
                }) {
                    LobbySeat(session.players.getOrNull(0), viewerPlayerId)
                    Div({ classes("hidden", "sm:flex", "items-center", "justify-center") }) {
                        Span({ classes("text-xs", "font-bold", "text-slate-500", "uppercase") }) { Text("vs") }
                    }
                    LobbySeat(session.players.getOrNull(1), viewerPlayerId)
                }
            }
            LobbySettings(session)
        }
        TournamentSummary(session.tournament, session.players)
    }
}

@Composable
private fun LobbySeat(player: SessionPlayer?, viewerPlayerId: PlayerId?) {
    Div({
        classes("relative", "flex", "h-32", "w-full", "min-w-0", "items-center", "justify-center", "rounded-xl", "border", "px-6", "py-4")
        if (player == null) {
            classes("border-dashed", "border-slate-700", "bg-slate-900/55")
        } else {
            classes("border-slate-700", "bg-slate-900/55")
        }
    }) {
        Div({ classes("flex", "flex-col", "items-center", "justify-center", "gap-2") }) {
            SessionPlayerIcon(player, "size-14")
            if (player == null) {
                Div({ classes("flex", "flex-col", "items-center", "gap-0.5") }) {
                    P({ classes("max-w-48", "truncate", "text-center", "text-sm", "font-semibold", "text-slate-500") }) {
                        Text("Open seat")
                    }
                    P({ classes("text-xs", "text-slate-600") }) { Text("Waiting to join") }
                }
            } else {
                Div({ classes("flex", "min-w-0", "max-w-full", "flex-col", "items-center", "justify-center", "gap-0.5") }) {
                    Div({ classes("flex", "min-w-0", "max-w-full", "items-center", "justify-center", "gap-1.5") }) {
                        P({ classes("min-w-0", "max-w-40", "truncate", "text-center", "text-sm", "font-semibold", "text-slate-100") }) {
                            Text(player.profile.displayName)
                        }
                        if (player.id == viewerPlayerId) PlayerYouBadge()
                    }
                    player.elo?.let { EloBadge(it) }
                }
            }
        }
    }
}

@Composable
private fun LobbySettings(session: SessionSnapshot) {
    Div({
        classes(
            "grid", "border-t", "border-slate-800", "bg-slate-950/25",
            "divide-y", "divide-slate-700/70", "sm:grid-cols-3", "sm:divide-x", "sm:divide-y-0",
        )
    }) {
        LobbyOption("Mode") {
            GameTypeBadge(session.gameOptions, session.tournament, BadgeSize.Large)
        }
        LobbyOption("Time control") {
            Badge(Color.Neutral, size = BadgeSize.Large) {
                LucideClock(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "fill-none", "stroke-current")
                })
                Text(session.gameOptions.timeControl.format())
            }
        }
        LobbyOption("Visibility") {
            Badge(
                if (session.gameOptions.visibility == GameVisibility.Public) Color.Sky else Color.Yellow,
                size = BadgeSize.Large,
            ) {
                when (session.gameOptions.visibility) {
                    GameVisibility.Public -> LucideEye(Modifier.ariaHidden().attrsModifier {
                        classes("size-4")
                    })
                    GameVisibility.Private -> LucideEyeOff(Modifier.ariaHidden().attrsModifier {
                        classes("size-4")
                    })
                }
                Text(session.gameOptions.visibility.name)
            }
        }
    }
}

@Composable
private fun LobbyOption(label: String, content: @Composable () -> Unit) {
    SessionMetric(label, content = content)
}
