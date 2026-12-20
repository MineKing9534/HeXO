package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import org.jetbrains.compose.web.attributes.AttrsScope
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
internal fun SessionSectionLabel(text: String) {
    Span({ classes("text-xs", "font-semibold", "tracking-wide", "text-slate-500", "uppercase") }) {
        Text(text)
    }
}

@Composable
internal fun SessionMetric(
    label: String,
    valueColor: String = "text-slate-100",
    content: @Composable () -> Unit,
) {
    Div({ classes("flex", "items-center", "justify-between", "gap-4", "px-4", "py-3.5", "sm:block", "sm:text-center") }) {
        SessionSectionLabel(label)
        P({ classes("font-bold", "tabular-nums", valueColor, "sm:mt-1", "sm:text-lg") }) {
            content()
        }
    }
}

@Composable
internal fun SessionPlayerIcon(player: Player?, size: String = "size-11", compact: Boolean = false) {
    Div({ classes("relative", size, "shrink-0") }) {
        Div({
            classes("grid", "size-full", "place-items-center", "overflow-hidden", "rounded-full", "border", "text-sm", "font-bold")
            playerIconColor(player)
        }) {
            val avatarUrl = player?.profile?.avatarUrl
            if (avatarUrl != null) {
                Img(avatarUrl, "") { classes("size-full", "object-cover") }
            } else if (player != null) {
                Img("https://cdn.discordapp.com/embed/avatars/1.png", "") { classes("size-full", "object-cover") }
            } else {
                Text("?")
            }
        }
        (player as? SessionPlayer)?.let {
            Span({
                classes("absolute", "rounded-full", "border-slate-950")
                if (compact) {
                    classes("-right-0.5", "-bottom-0.5", "size-2", "border")
                } else {
                    classes("right-0", "bottom-0", "size-3", "border-2")
                }
                when (it.connectionStatus) {
                    SessionPlayerConnectionStatus.Connected -> classes("bg-emerald-400")
                    SessionPlayerConnectionStatus.Orphaned -> classes("bg-amber-400")
                    SessionPlayerConnectionStatus.Disconnected -> classes("bg-rose-400")
                }
            })
        }
    }
}

private fun AttrsScope<*>.playerIconColor(player: Player?) {
    when {
        player == null -> classes("border-dashed", "border-slate-600", "text-slate-600")
        player !is SessionPlayer -> classes("border-slate-600/70", "bg-slate-800/60", "text-slate-300")
        player.connectionStatus == SessionPlayerConnectionStatus.Connected ->
            classes("border-slate-600/70", "bg-slate-800/60", "text-slate-300")
        player.connectionStatus == SessionPlayerConnectionStatus.Orphaned ->
            classes("border-amber-400/30", "bg-amber-500/10", "text-amber-200")
        else -> classes("border-slate-600", "bg-slate-800/60", "text-slate-400")
    }
}
