@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.web.components.navigation

import androidx.compose.runtime.Composable
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Text

enum class PageHeroAccent(val iconClasses: List<String>, val eyebrowClass: String) {
    Sky(
        iconClasses = listOf("border-sky-400/25", "from-sky-400/20", "to-indigo-400/10", "text-sky-300", "shadow-sky-950/30"),
        eyebrowClass = "text-sky-300",
    ),
    Emerald(
        iconClasses = listOf("border-emerald-400/25", "from-emerald-400/20", "to-teal-400/10", "text-emerald-300", "shadow-emerald-950/30"),
        eyebrowClass = "text-emerald-300",
    ),
}

@Composable
fun PageHero(
    eyebrow: String,
    title: String,
    description: String,
    accent: PageHeroAccent = PageHeroAccent.Sky,
    compact: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val iconMargin = if (compact) "mb-4" else "mb-6"
    val iconSize = if (compact) "size-12" else "size-16"
    val iconRadius = if (compact) "rounded-xl" else "rounded-2xl"
    val eyebrowMargin = if (compact) "mb-2" else "mb-3"
    val titleSize = if (compact) "text-2xl" else "text-3xl"
    val titleSizeSmall = if (compact) "sm:text-3xl" else "sm:text-5xl"
    val descriptionMargin = if (compact) "mt-2" else "mt-4"
    val descriptionWidth = if (compact) "max-w-md" else "max-w-xl"

    Div({ classes("text-center") }) {
        Div({
            classes("mx-auto", iconMargin, "grid", iconSize, "place-items-center", iconRadius, "border", "bg-gradient-to-br", "shadow-lg")
            classes(accent.iconClasses)
        }) {
            icon()
        }
        P({
            classes(eyebrowMargin, "text-xs", "font-semibold", "uppercase", "tracking-[0.24em]", accent.eyebrowClass)
        }) {
            Text(eyebrow)
        }
        H1({
            classes("font-bold", "tracking-tight", "text-white", titleSize, titleSizeSmall)
        }) {
            Text(title)
        }
        P({
            classes("mx-auto", descriptionMargin, descriptionWidth, "text-sm", "leading-relaxed", "text-slate-400")
            if (!compact) classes("sm:text-base")
        }) {
            Text(description)
        }
    }
}
