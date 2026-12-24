package de.mineking.hexo.web.components.controls

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideX
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.Text

@Composable
fun Dialog(
    title: String?,
    onClose: () -> Unit,
    supportingText: String? = null,
    actionRow: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Div({
        onClick { onClose() }
        classes(
            "fixed", "inset-0", "z-50", "grid", "place-items-center", "bg-slate-950/75",
            "p-3", "backdrop-blur-sm", "sm:p-6",
        )
    }) {
        Div({
            onClick { it.stopPropagation() }
            attr("role", "dialog")
            attr("aria-label", title ?: "Dialog")
            classes(
                "relative", "flex", "max-h-[calc(100dvh-1.5rem)]", "w-full", "max-w-xl", "flex-col",
                "overflow-hidden", "rounded-2xl", "border", "border-slate-700/70", "bg-slate-900",
                "shadow-2xl", "shadow-black/40", "sm:max-h-[calc(100dvh-3rem)]",
            )
        }) {
            DialogHeader(title, supportingText, onClose)
            Div({ classes("min-h-0", "overflow-y-auto", "overscroll-contain", "p-5", "sm:p-6") }) {
                Div({ classes("flex", "flex-col", "gap-3") }) { content() }
            }
            if (actionRow != null) {
                Div({
                    classes(
                        "flex", "shrink-0", "flex-wrap", "items-center", "justify-end", "gap-3",
                        "border-t", "border-slate-800", "bg-slate-950/35", "px-5", "py-4", "sm:px-6",
                    )
                }) {
                    actionRow()
                }
            }
        }
    }
}

@Composable
private fun DialogHeader(title: String?, supportingText: String?, onClose: () -> Unit) {
    Div({
        classes("flex", "shrink-0", "items-start", "justify-between", "gap-4", "px-5", "pt-5", "sm:px-6", "sm:pt-6")
        if (title != null) classes("border-b", "border-slate-800", "pb-5", "sm:pb-6")
    }) {
        Div({ classes("min-w-0", "flex-1") }) {
            if (title != null) {
                H1({ classes("break-words", "text-xl", "font-semibold", "tracking-tight", "text-slate-100", "sm:text-2xl") }) {
                    Text(title)
                }
                if (supportingText != null) {
                    Div({ classes("mt-2", "text-sm", "leading-relaxed", "text-slate-400") }) {
                        Text(supportingText)
                    }
                }
            }
        }
        DialogCloseButton(onClose)
    }
}

@Composable
private fun DialogCloseButton(onClose: () -> Unit) {
    Button({
        attr("type", "button")
        attr("aria-label", "Close dialog")
        classes(
            "-mr-1", "-mt-1", "grid", "size-9", "shrink-0", "cursor-pointer", "place-items-center", "rounded-xl",
            "border", "border-slate-700/60", "bg-slate-800/50", "text-slate-400", "transition-colors",
            "hover:border-slate-600", "hover:bg-slate-800", "hover:text-slate-100",
            "focus-visible:outline", "focus-visible:outline-2", "focus-visible:outline-offset-2",
            "focus-visible:outline-slate-400",
        )
        onClick { onClose() }
    }) {
        LucideX(Modifier.ariaHidden().attrsModifier { classes("size-4") })
    }
}
