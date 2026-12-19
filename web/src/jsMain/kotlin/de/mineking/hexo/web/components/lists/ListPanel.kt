package de.mineking.hexo.web.components.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import de.mineking.hexo.web.components.controls.ScrollableView
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.Li
import org.jetbrains.compose.web.dom.Ul
import org.w3c.dom.HTMLDivElement

@Composable
fun <T> ListPanel(
    items: List<T>,
    itemKey: (T) -> Any,
    attrs: AttrBuilderContext<HTMLDivElement>? = null,
    itemContent: @Composable (T) -> Unit,
) {
    ScrollableView(attrs) {
        Ul({
            classes(
                "m-0", "list-none", "overflow-hidden", "rounded-xl", "border", "border-slate-800/80",
                "bg-slate-950/35",
            )
        }) {
            items.forEach { item ->
                key(itemKey(item)) {
                    Li({
                        classes(
                            "border-t", "border-slate-800/80", "first:border-transparent",
                            "transition-colors", "duration-200", "hover:bg-slate-800/20",
                        )
                    }) {
                        itemContent(item)
                    }
                }
            }
        }
    }
}
