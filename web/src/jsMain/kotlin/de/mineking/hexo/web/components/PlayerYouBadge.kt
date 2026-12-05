package de.mineking.hexo.web.components

import androidx.compose.runtime.Composable
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
internal fun PlayerYouBadge() {
    Span({
        classes("shrink-0", "rounded", "bg-sky-400/15", "px-1.5", "py-1", "text-[12px]", "font-semibold", "leading-none", "text-sky-200")
        attr("aria-label", "Your profile")
    }) { Text("You") }
}
