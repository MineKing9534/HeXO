package de.mineking.hexo.web.components.controls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.web.events.SyntheticMouseEvent
import de.mineking.hexo.web.components.navigation.MobileDrawerHandle
import kotlinx.browser.window
import org.jetbrains.compose.web.dom.AttrBuilderContext
import org.jetbrains.compose.web.dom.ContentBuilder
import org.jetbrains.compose.web.dom.Div
import org.w3c.dom.HTMLDivElement
import org.w3c.dom.events.EventListener
import org.w3c.dom.events.MouseEvent

internal const val COLLAPSED_HEIGHT = 8.0
internal const val DEFAULT_DRAWER_HEIGHT = 75.0
private const val MIN_EXPANDED_HEIGHT = 20.0
private const val MAX_DRAWER_HEIGHT = 85.0
private const val FLING_VELOCITY = 0.5
private const val COLLAPSE_FLING_VELOCITY = 0.3

private class MobileDrawerState {
    var expanded by mutableStateOf(false)
    var height by mutableStateOf(DEFAULT_DRAWER_HEIGHT)
    var dragging by mutableStateOf(false)
    var snapInstant by mutableStateOf(false)

    fun toggle() {
        if (expanded) {
            expanded = false
        } else {
            height = height.coerceAtLeast(MIN_EXPANDED_HEIGHT)
            expanded = true
        }
    }

    fun resize(height: Double) {
        this.height = height.coerceIn(COLLAPSED_HEIGHT, MAX_DRAWER_HEIGHT)
        expanded = this.height > COLLAPSED_HEIGHT
    }

    fun finishDrag(velocity: Double) {
        dragging = false
        snapInstant = velocity >= FLING_VELOCITY || velocity <= -COLLAPSE_FLING_VELOCITY
        if (snapInstant) window.setTimeout({ snapInstant = false }, 100)
        when {
            velocity >= FLING_VELOCITY -> {
                height = MAX_DRAWER_HEIGHT
                expanded = true
            }
            velocity <= -COLLAPSE_FLING_VELOCITY -> expanded = false
            height < MIN_EXPANDED_HEIGHT -> expanded = false
            else -> {
                height = height.coerceAtLeast(MIN_EXPANDED_HEIGHT)
                expanded = true
            }
        }
    }
}

private fun panelClasses(drawer: MobileDrawerState, mobileDrawer: Boolean) = buildList {
    if (!mobileDrawer) return@buildList
    addAll(
        listOf(
            "absolute", "inset-x-0", if (drawer.expanded) "z-30" else "z-10",
            "flex", "w-full", "shrink-0", "flex-col", "overflow-hidden", "overscroll-none",
            "border", "border-slate-700/70", "bg-slate-950/95", "px-4",
            "shadow-[0_-16px_48px_rgba(0,0,0,0.5)]", "backdrop-blur-xl", "transition-[height]",
            drawerTransitionClass(drawer), "ease-out", "max-h-[calc(100dvh-8rem)]", "rounded-t-3xl",
            "bottom-0",
        ),
    )
    if (drawer.expanded) {
        addAll(listOf("h-(--mobile-drawer-height)", "pt-3", "pb-[max(1rem,env(safe-area-inset-bottom))]"))
    } else {
        addAll(listOf("h-11", "pt-1"))
    }
}

private fun drawerTransitionClass(drawer: MobileDrawerState) = when {
    drawer.dragging || drawer.snapInstant -> "duration-0"
    !drawer.expanded -> "duration-50"
    else -> "duration-100"
}

@Composable
private fun PanelContent(
    mobileDrawer: Boolean,
    drawerExpanded: Boolean,
    content: ContentBuilder<HTMLDivElement>,
) {
    Div({
        classes("flex", "min-h-0", "flex-1", "flex-col", "transition-opacity", "duration-100")
        if (mobileDrawer && !drawerExpanded) {
            classes("pointer-events-none", "opacity-0", "md:pointer-events-auto", "md:opacity-100", "hidden", "md:flex")
        }
    }) {
        content(this)
    }
}

@Composable
fun ResizableTrailingPanel(
    defaultWidth: Int,
    minWidth: Int,
    maxWidth: Int,
    attrs: AttrBuilderContext<HTMLDivElement>,
    mobileDrawer: Boolean = false,
    content: ContentBuilder<HTMLDivElement>,
) {
    var width by remember { mutableStateOf(defaultWidth) }
    var resizing by remember { mutableStateOf(false) }
    val drawer = remember { MobileDrawerState() }

    ResizeEffect(resizing, minWidth, maxWidth, { width = it }, { resizing = false })

    Div({
        attrs()
        style {
            property("--sidebar-width", "${width}px")
            if (mobileDrawer) property("--mobile-drawer-height", "${drawer.height}dvh")
        }
        classes(*panelClasses(drawer, mobileDrawer).toTypedArray())
    }) {
        ResizeHandle(resizing) { event ->
            event.preventDefault()
            resizing = true
        }
        if (mobileDrawer) {
            MobileDrawerHandle(
                expanded = drawer.expanded,
                onClick = drawer::toggle,
                onDragStart = { drawer.dragging = true },
                onDrag = drawer::resize,
                onDragEnd = drawer::finishDrag,
                onDragCancel = { drawer.dragging = false },
            )
        }
        PanelContent(mobileDrawer, drawer.expanded, content)
    }
}

@Composable
private fun ResizeEffect(
    resizing: Boolean,
    minWidth: Int,
    maxWidth: Int,
    onResize: (Int) -> Unit,
    onResizeEnd: () -> Unit,
) {
    DisposableEffect(resizing) {
        if (!resizing) return@DisposableEffect onDispose {}

        val mouseMove = EventListener { event ->
            event.preventDefault()
            val mouseEvent = event as MouseEvent
            onResize((window.innerWidth - mouseEvent.clientX).coerceIn(minWidth, maxWidth))
        }
        val mouseUp = EventListener {
            onResizeEnd()
        }

        window.addEventListener("mousemove", mouseMove)
        window.addEventListener("mouseup", mouseUp)
        onDispose {
            window.removeEventListener("mousemove", mouseMove)
            window.removeEventListener("mouseup", mouseUp)
        }
    }
}

@Composable
private fun ResizeHandle(
    resizing: Boolean,
    onResizeStart: (SyntheticMouseEvent) -> Unit,
) {
    Div({
        onMouseDown(onResizeStart)
        classes("group", "absolute", "-left-1", "top-0", "hidden", "h-full", "w-2", "cursor-col-resize", "place-items-center", "md:grid")
        if (resizing) {
            classes("bg-slate-700/30")
        } else {
            classes("hover:bg-slate-700/20")
        }
    }) {
        Div({
            classes("h-10", "w-1", "rounded-full", "bg-slate-600", "opacity-60", "transition", "group-hover:opacity-100")
        })
    }
}
