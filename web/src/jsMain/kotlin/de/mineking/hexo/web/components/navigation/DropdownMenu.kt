package de.mineking.hexo.web.components.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import kotlinx.browser.document
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.w3c.dom.Node
import org.w3c.dom.events.EventListener

@Composable
fun DropdownMenu(
    label: @Composable () -> Unit,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    Div({
        classes("relative", "min-w-0")
        ref { element ->
            val pointerDown = EventListener { event ->
                val target = event.target
                if (target !is Node || !element.contains(target)) open = false
            }

            document.addEventListener("pointerdown", pointerDown)
            onDispose { document.removeEventListener("pointerdown", pointerDown) }
        }
    }) {
        Button({
            classes(
                "flex", "w-full", "cursor-pointer", "items-center", "justify-between", "gap-2", "rounded-lg", "border",
                "border-slate-700", "bg-slate-900/90", "px-3", "py-2.5", "text-sm", "font-semibold", "text-slate-200",
                "shadow-lg", "shadow-black/20", "transition", "hover:border-slate-600", "hover:bg-slate-800/80",
                "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
            )
            attr("aria-expanded", open.toString())
            onClick { open = !open }
        }) {
            Div({ classes("min-w-0", "flex-1", "truncate") }) { label() }
            LucideChevronDown(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0", "transition-transform")
                if (open) classes("rotate-180")
            })
        }
        if (open) {
            Div({
                classes(
                    "absolute", "inset-x-0", "top-[calc(100%+0.5rem)]", "z-40", "grid", "gap-1",
                    "rounded-xl", "border", "border-slate-700", "bg-slate-950/98", "p-1.5",
                    "shadow-2xl", "shadow-black/50", "backdrop-blur-md",
                )
            }) {
                content { open = false }
            }
        }
    }
}
