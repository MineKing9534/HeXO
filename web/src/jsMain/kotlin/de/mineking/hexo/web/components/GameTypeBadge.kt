package de.mineking.hexo.web.components

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCircleMinus
import com.varabyte.kobweb.silk.components.icons.lucide.LucideStar
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTrophy
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.TournamentMatchSnapshot
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.HTMLSpanElement

@Composable
fun GameTypeBadge(
    options: GameOptions,
    tournament: TournamentMatchSnapshot?,
    size: BadgeSize = BadgeSize.Small,
    attrs: AttrBuilderContext<HTMLSpanElement>? = null,
) {
    Badge(
        color = when {
            tournament != null -> Color.Sky
            options.rated -> Color.Yellow
            else -> Color.Emerald
        },
        attrs = attrs,
        size = size,
    ) {
        when {
            tournament != null -> {
                LucideTrophy(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "text-current")
                })
                Text("Tournament")
            }
            options.rated -> {
                LucideStar(Modifier.ariaHidden().attrsModifier {
                    classes("fill-current", "size-4", "text-amber-300")
                })
                Text("Rated")
            }
            else -> {
                LucideCircleMinus(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "text-current")
                })
                Text("Casual")
            }
        }
    }
}
