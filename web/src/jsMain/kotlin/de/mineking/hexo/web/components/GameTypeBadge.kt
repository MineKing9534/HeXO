package de.mineking.hexo.web.components

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCircleMinus
import com.varabyte.kobweb.silk.components.icons.lucide.LucideFlaskConical
import com.varabyte.kobweb.silk.components.icons.lucide.LucideStar
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTrophy
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.HTMLSpanElement

@Composable
fun GameTypeBadge(
    options: GameOptions,
    size: BadgeSize = BadgeSize.Small,
    attrs: AttrBuilderContext<HTMLSpanElement>? = null,
) {
    val mode = options.mode
    Badge(
        color = when (mode) {
            is GameMode.Casual -> Color.Emerald
            is GameMode.Rated -> Color.Yellow
            is GameMode.Testing -> Color.Neutral
            is GameMode.Tournament -> Color.Sky
        },
        attrs = attrs,
        size = size,
    ) {
        when (mode) {
            is GameMode.Casual -> {
                LucideCircleMinus(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "text-current")
                })
                Text("Casual")
            }
            is GameMode.Rated -> {
                LucideStar(Modifier.ariaHidden().attrsModifier {
                    classes("fill-current", "size-4", "text-amber-300")
                })
                Text("Rated")
            }
            is GameMode.Testing -> {
                LucideFlaskConical(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "text-current")
                })
                Text("Testing")
            }
            is GameMode.Tournament -> {
                LucideTrophy(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "text-current")
                })
                Text("Tournament")
            }
        }
    }
}
