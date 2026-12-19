package de.mineking.hexo.web.components.cards

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.css.role
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTriangleAlert
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H2
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
fun TechnicalErrorCard() {
    StatusCard(compact = true) {
        TechnicalErrorState()
    }
}

@Composable
fun TechnicalErrorState() {
    Div({
        classes("mx-auto", "flex", "w-full", "max-w-md", "items-start", "gap-3", "px-4", "py-6")
        role("alert")
    }) {
        Span({
            classes(
                "grid", "size-9", "shrink-0", "place-items-center", "rounded-lg", "border",
                "border-rose-400/25", "bg-rose-500/10", "text-rose-300",
            )
        }) {
            LucideTriangleAlert(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }
        Div({ classes("min-w-0") }) {
            H2({ classes("text-sm", "font-semibold", "leading-5", "text-slate-200") }) {
                Text("Unable to load content")
            }
            P({ classes("mt-1", "text-xs", "leading-relaxed", "text-slate-400") }) {
                Text("A technical error occurred. Please refresh the page to try again.")
            }
        }
    }
}
