package de.mineking.hexo.web.pages.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaHidden
import com.varabyte.kobweb.compose.css.role
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronRight
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileStatistics
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.loadValue
import de.mineking.hexo.web.components.DataProviderIndicator
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.layout.AppRoute
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.math.roundToInt

@Composable
internal fun ProfilePreview(profile: Profile, index: Int, active: Boolean) {
    var statistics by remember(profile) { mutableStateOf<EntityState<ProfileStatistics, Nothing>>(EntityState.Loading) }
    LaunchedEffect(profile) { statistics = loadValue { profile.retrieveStatistics() } }
    val stats = (statistics as? EntityState.Data)?.value

    Anchor(AppRoute.Profile(profile.id), {
        id("profile-suggestion-$index")
        role("option")
        attr("aria-selected", active.toString())
        classes(
            "group", "flex", "min-h-16", "w-full", "items-center", "gap-3", "border-b", "border-slate-800",
            "px-4", "py-3", "text-left", "text-slate-100", "transition-colors", "last:border-b-0",
            "hover:bg-slate-800/80", "focus-visible:outline-none", "focus-visible:ring-2", "focus-visible:ring-inset", "focus-visible:ring-sky-400",
        )
        if (active) classes("bg-slate-800/80")
    }) {
        Div({ classes("flex", "min-w-0", "flex-1", "items-center", "gap-3") }) {
            ProfileAvatar(profile)
            P({ classes("min-w-0", "truncate", "text-base", "font-semibold") }) { Text(profile.displayName) }
        }
        Div({ classes("grid", "grid-cols-3", "gap-2.5", "text-right", "sm:gap-5") }) {
            ProfilePreviewStat(stats?.totalGames?.total?.toString() ?: "—", "Games")
            ProfilePreviewStat(stats?.totalGames?.winRate?.let { "${(it * 100).roundToInt()}%" } ?: "—", "Win rate")
            ProfilePreviewStat(stats?.rating?.current?.elo?.toString() ?: "—", "Rating")
        }
        profile.provider?.let { DataProviderIndicator(it) }
        LucideChevronRight(Modifier.ariaHidden().attrsModifier {
            classes("size-4", "shrink-0", "text-slate-500", "transition-colors", "group-hover:text-sky-300")
        })
    }
}

@Composable
private fun ProfilePreviewStat(value: String, label: String) {
    Div({ classes("w-12", "sm:w-14") }) {
        P({ classes("text-sm", "font-semibold", "tabular-nums", "text-slate-200") }) { Text(value) }
        P({ classes("mt-0.5", "text-xs", "text-slate-500") }) { Text(label) }
    }
}

@Composable
internal fun ProfileAvatar(profile: Profile, large: Boolean = false) {
    val size = if (large) "size-16" else "size-10"
    val url = profile.avatarUrl
    if (url != null) {
        Img(src = url, alt = "", attrs = {
            classes(size, "shrink-0", "rounded-full", "object-cover")
            attr("loading", "lazy")
        })
    } else {
        Span({
            classes("grid", size, "shrink-0", "place-items-center", "rounded-full", "bg-slate-700", "text-slate-200")
            if (large) classes("text-2xl", "font-semibold")
            ariaHidden()
        }) { Text(profile.displayName.take(1).uppercase()) }
    }
}
