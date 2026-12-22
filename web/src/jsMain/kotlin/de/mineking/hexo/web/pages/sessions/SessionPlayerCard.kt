package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCheck
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.web.board.PlayerName
import de.mineking.hexo.web.board.gamePlayer
import de.mineking.hexo.web.components.EloBadge
import de.mineking.hexo.web.components.PlayerYouBadge
import de.mineking.hexo.web.components.cards.SubCard
import de.mineking.hexo.web.components.cards.SubCardVariant
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.layout.AppRoute
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
internal fun SessionPlayerCard(
    player: Player?,
    isYou: Boolean = false,
    readyLabel: String? = null,
    winner: Boolean = false,
    eloAdjustment: Int? = null,
    showColor: Boolean = true,
) {
    SubCard({
        classes(
            "relative", "flex", "h-32", "w-full", "min-w-0", "items-center", "justify-center", "overflow-hidden",
            "rounded-xl", "px-6", "py-4", "text-center", "transition",
        )
        if (player == null) classes("border-dashed")
    }, if (winner) SubCardVariant.Highlighted else SubCardVariant.Deep) {
        if (player != null && readyLabel != null) SessionReadyBadge(readyLabel)
        Div({ classes("flex", "min-w-0", "max-w-full", "flex-col", "items-center", "justify-center", "gap-2") }) {
            SessionPlayerIcon(player, "size-14")
            if (player == null) {
                Div({ classes("flex", "flex-col", "items-center", "gap-0.5") }) {
                    P({ classes("max-w-48", "truncate", "text-center", "text-sm", "font-semibold", "text-slate-500") }) {
                        Text("Open seat")
                    }
                    P({ classes("text-xs", "text-slate-600") }) { Text("Waiting to join") }
                }
            } else {
                SessionPlayerCardDetails(player, isYou, winner, eloAdjustment, showColor)
            }
        }
    }
}

@Composable
private fun SessionPlayerCardDetails(player: Player, isYou: Boolean, winner: Boolean, eloAdjustment: Int?, showColor: Boolean) {
    Div({ classes("flex", "min-w-0", "max-w-full", "flex-col", "items-center", "justify-center", "gap-1") }) {
        Div({ classes("flex", "min-w-0", "max-w-full", "items-center", "justify-center", "gap-1.5") }) {
            if (showColor) {
                val profileId = player.profile.reference?.id
                if (profileId != null) {
                    Anchor(AppRoute.Profile(profileId), {
                        classes("min-w-0", "max-w-full", "hover:underline")
                    }) {
                        PlayerName(player.gamePlayer) {
                            classes(if (winner) "text-emerald-200" else "text-slate-100")
                        }
                    }
                } else {
                    PlayerName(player.gamePlayer) {
                        classes("min-w-0", "max-w-full", if (winner) "text-emerald-200" else "text-slate-100")
                    }
                }
            } else {
                val profileId = player.profile.reference?.id
                if (profileId != null) {
                    Anchor(AppRoute.Profile(profileId), {
                        classes("min-w-0", "max-w-52", "truncate", "text-slate-100", "hover:underline")
                    }) { Text(player.profile.displayName) }
                } else {
                    Span({ classes("min-w-0", "max-w-52", "truncate", "text-slate-100") }) {
                        Text(player.profile.displayName)
                    }
                }
            }
            if (isYou) PlayerYouBadge()
        }
        player.elo?.let { EloBadge(it, eloAdjustment) }
    }
}

@Composable
private fun SessionReadyBadge(label: String) {
    Span({
        classes(
            "absolute", "right-3", "top-3", "inline-flex", "items-center", "gap-1.5",
            "text-xs", "font-medium", "text-sky-300",
        )
        attr("aria-label", label)
    }) {
        LucideCheck(Modifier.ariaHidden().attrsModifier { classes("size-3.5") })
        Text("Ready")
    }
}
