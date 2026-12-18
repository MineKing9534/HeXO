package de.mineking.hexo.web.components

import org.jetbrains.compose.web.attributes.AttrsScope

enum class Color {
    Neutral,
    Emerald,
    Sky,
    Yellow,
    Rose,
}

internal fun AttrsScope<*>.solidButtonClasses(color: Color, enabled: Boolean) {
    classes(
        "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-offset-2",
        "focus-visible:ring-offset-slate-900",
    )
    focusRingClasses(color)
    if (enabled) {
        classes("cursor-pointer")
    } else {
        classes("cursor-not-allowed", "opacity-50")
    }

    classes("text-slate-950", "shadow-md")
    when (color) {
        Color.Neutral -> {
            classes("border-slate-300/70", "bg-slate-300", "shadow-slate-950/20")
            if (enabled) classes("hover:bg-slate-200")
        }
        Color.Emerald -> {
            classes("border-emerald-300/70", "bg-emerald-300", "shadow-emerald-950/20")
            if (enabled) classes("hover:bg-emerald-200")
        }
        Color.Sky -> {
            classes("border-sky-400/70", "bg-sky-400", "shadow-sky-950/20")
            if (enabled) classes("hover:bg-sky-300")
        }
        Color.Yellow -> {
            classes("border-amber-300/70", "bg-amber-300", "shadow-amber-950/20")
            if (enabled) classes("hover:bg-amber-200")
        }
        Color.Rose -> {
            classes("border-rose-400/70", "bg-rose-400", "shadow-rose-950/20")
            if (enabled) classes("hover:bg-rose-300")
        }
    }
}

private fun AttrsScope<*>.focusRingClasses(color: Color) {
    when (color) {
        Color.Neutral -> classes("focus-visible:ring-slate-300/70")
        Color.Emerald -> classes("focus-visible:ring-emerald-300/70")
        Color.Sky -> classes("focus-visible:ring-sky-300/70")
        Color.Yellow -> classes("focus-visible:ring-amber-300/70")
        Color.Rose -> classes("focus-visible:ring-rose-300/70")
    }
}

internal fun AttrsScope<*>.colorClasses(color: Color) {
    when (color) {
        Color.Neutral -> classes("border-slate-700", "bg-slate-950/60", "text-slate-300")
        Color.Emerald -> classes("border-emerald-500/40", "bg-emerald-500/15", "text-emerald-300")
        Color.Sky -> classes("border-sky-500/40", "bg-sky-500/15", "text-sky-300")
        Color.Yellow -> classes("border-yellow-400/40", "bg-yellow-400/15", "text-yellow-200")
        Color.Rose -> classes("border-rose-400/40", "bg-rose-500/15", "text-rose-400")
    }
}

internal fun AttrsScope<*>.colorButtonClasses(color: Color, enabled: Boolean) {
    if (!enabled) {
        classes("border-slate-700", "bg-slate-800", "text-slate-300")
        return
    }

    when (color) {
        Color.Neutral -> classes(
            "border-slate-600/80", "bg-slate-950", "text-slate-300", "disabled:text-slate-400",
            "not-disabled:hover:bg-slate-700", "not-disabled:hover:text-slate-100",
        )

        Color.Emerald -> classes(
            "border-emerald-500/40", "bg-emerald-500/15", "text-emerald-300",
            "hover:bg-emerald-500/25", "hover:text-emerald-100",
        )

        Color.Sky -> classes("border-sky-500/40", "bg-sky-500/15", "text-sky-300", "hover:bg-sky-500/25")
        Color.Yellow -> classes("border-yellow-400/40", "bg-yellow-400/15", "text-yellow-200", "hover:bg-yellow-400/25")
        Color.Rose -> classes("border-rose-400/40", "bg-rose-500/15", "text-rose-400", "hover:bg-rose-500/25")
    }
}
