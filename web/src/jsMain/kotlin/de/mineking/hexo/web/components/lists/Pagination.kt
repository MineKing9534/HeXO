package de.mineking.hexo.web.components.lists

import androidx.compose.runtime.Composable
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronLeft
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronRight
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

@Composable
fun Pagination(
    currentPage: Int,
    totalPages: Int,
    surroundingPageCount: Int = 2,
    onPageChange: (Int) -> Unit,
) {
    val surroundingPages = surroundingPages(currentPage, surroundingPageCount, totalPages)

    Div({
        classes(
            "flex", "shrink-0", "items-center", "justify-center", "gap-1", "rounded-xl", "border",
            "border-slate-800", "bg-slate-950/60", "p-1",
            "sm:gap-5",
        )
        attr("aria-label", "Pagination")
        attr("role", "navigation")
    }) {
        PaginationArrowButton("Previous page", currentPage > 1, { onPageChange(currentPage - 1) }) {
            LucideChevronLeft(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "transition-transform")
                if (currentPage > 1) classes("group-hover:-translate-x-0.5")
            })
        }

        Div({
            classes("flex", "shrink-0", "gap-1")
        }) {
            surroundingPages.forEach { page ->
                PaginationPageButton(page, page == currentPage, page.minus(currentPage).absoluteValue, onPageChange)
            }
        }

        PaginationArrowButton("Next page", currentPage < totalPages, { onPageChange(currentPage + 1) }) {
            LucideChevronRight(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "transition-transform")
                if (currentPage < totalPages) classes("group-hover:translate-x-0.5")
            })
        }
    }
}

@Composable
private fun PaginationArrowButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Button({
        classes(
            "group", "grid", "size-8", "place-items-center", "rounded-lg", "border-0", "bg-transparent",
            "transition", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/40",
        )
        if (enabled) {
            classes("cursor-pointer", "text-slate-400", "hover:bg-slate-800", "hover:text-slate-100")
        } else {
            classes("text-slate-700")
            disabled()
        }
        attr("aria-label", label)
        onClick { onClick() }
    }) {
        icon()
    }
}

@Composable
private fun PaginationPageButton(page: Int, current: Boolean, distance: Int, onPageChange: (Int) -> Unit) {
    if (current) {
        Span({
            classes(
                "grid", "size-8", "place-items-center", "rounded-lg", "bg-emerald-500/15", "text-sm", "font-bold",
                "tabular-nums", "text-emerald-200", "ring-1", "ring-emerald-400/30",
            )
            attr("aria-current", "page")
            attr("aria-label", "Page $page, current page")
        }) {
            Text("$page")
        }
    } else {
        Button({
            classes(
                "grid", "size-8", "cursor-pointer", "place-items-center", "rounded-lg", "border-0",
                "bg-transparent", "text-sm", "font-medium", "tabular-nums", "text-slate-500", "transition",
                "hover:bg-slate-800", "hover:text-slate-200", "focus:outline-none", "focus-visible:ring-2",
                "focus-visible:ring-slate-500/60",
            )
            if (distance > 1) classes("hidden", "sm:grid")
            attr("aria-label", "Go to page $page")
            onClick { onPageChange(page) }
        }) {
            Text("$page")
        }
    }
}

private val Int.absoluteValue get() = if (this < 0) -this else this

private fun surroundingPages(currentPage: Int, surroundingPageCount: Int, totalPages: Int): IntRange {
    val firstPage = maxOf(1, currentPage - surroundingPageCount)
    val lastPage = minOf(totalPages, currentPage + surroundingPageCount)
    return firstPage..lastPage
}
