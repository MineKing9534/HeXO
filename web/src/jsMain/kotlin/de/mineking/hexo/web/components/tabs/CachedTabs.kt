@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.web.components.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Text

/** A tab with a composable header whose panel remains composed after its first selection. */
data class CachedTab<T : Any>(
    val id: T,
    val header: @Composable () -> Unit,
)

/** Renders tab content lazily, then keeps visited panels mounted to preserve their state. */
@Composable
fun <T : Any> CachedTabs(
    tabs: List<CachedTab<T>>,
    selected: T,
    ariaLabel: String,
    onSelect: (T) -> Unit,
    content: @Composable (tab: T, selected: Boolean, tabBar: @Composable () -> Unit) -> Unit,
) {
    var visited by remember { mutableStateOf(setOf(selected)) }
    LaunchedEffect(selected) {
        visited = visited + selected
    }

    Div({ classes("flex", "min-h-0", "w-full", "flex-1", "flex-col") }) {
        tabs.forEach { tab ->
            val isSelected = tab.id == selected
            if (isSelected || tab.id in visited) {
                Div({
                    classes("min-h-0", "w-full", "flex-1", "flex-col")
                    if (isSelected) classes("flex") else classes("hidden")
                    attr("aria-hidden", (!isSelected).toString())
                }) {
                    key(tab.id) {
                        content(tab.id, isSelected) {
                            CachedTabButtons(tabs, selected, ariaLabel, onSelect)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Any> CachedTabButtons(
    tabs: List<CachedTab<T>>,
    selected: T,
    ariaLabel: String,
    onSelect: (T) -> Unit,
) {
    Div({
        attr("aria-label", ariaLabel)
        attr("role", "group")
        classes(
            "flex", "w-full", "items-center", "gap-1", "rounded-xl", "border", "border-slate-800/80",
            "bg-slate-950/60", "p-1", "shadow-sm", "shadow-black/20",
        )
    }) {
        tabs.forEach { tab ->
            val isSelected = tab.id == selected
            Button({
                attr("type", "button")
                attr("aria-pressed", isSelected.toString())
                classes(
                    "flex-1", "min-h-11", "cursor-pointer", "inline-flex", "items-center", "justify-center", "gap-2",
                    "rounded-lg", "border", "px-4", "py-2.5", "text-center", "text-sm", "font-semibold",
                    "transition-all", "duration-200", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-inset",
                    "focus-visible:ring-sky-400",
                )
                if (isSelected) {
                    classes("border-slate-700/80", "bg-slate-800/90", "text-slate-100", "shadow-sm", "shadow-black/25")
                } else {
                    classes("border-transparent", "text-slate-400", "hover:bg-slate-800/55", "hover:text-slate-200")
                }
                onClick { onSelect(tab.id) }
            }) {
                tab.header()
            }
        }
    }
}
