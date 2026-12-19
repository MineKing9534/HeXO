package de.mineking.hexo.web.components.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.mineking.hexo.web.components.controls.COLLAPSED_HEIGHT
import de.mineking.hexo.web.components.controls.DEFAULT_DRAWER_HEIGHT
import kotlinx.browser.window
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import org.w3c.dom.events.EventListener
import org.w3c.dom.events.MouseEvent

private const val MAX_VELOCITY_SAMPLES = 3

@Composable
internal fun MobileDrawerHandle(
    expanded: Boolean,
    onClick: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Double) -> Unit,
    onDragEnd: (Double) -> Unit,
    onDragCancel: () -> Unit,
) {
    var dragged by remember { mutableStateOf(false) }

    Button({
        classes(
            "group", "mx-auto", "flex", "md:hidden", "h-8", "w-full", "shrink-0", "cursor-grab", "touch-none",
            "items-center", "justify-center", "rounded-full", "active:cursor-grabbing",
            "focus-visible:outline-none", "focus-visible:ring-2",
            "focus-visible:ring-inset", "focus-visible:ring-sky-400/60",
        )
        attr("aria-label", if (expanded) "Collapse sandbox drawer" else "Expand sandbox drawer")
        attr("aria-expanded", expanded.toString())
        ref { element ->
            element.style.setProperty("touch-action", "none")
            val controller = MobileDrawerPointerController(
                element = element,
                expanded = expanded,
                onDragStart = onDragStart,
                onDrag = onDrag,
                onDragEnd = { velocity ->
                    dragged = true
                    onDragEnd(velocity)
                    window.setTimeout({ dragged = false }, 0)
                },
                onDragCancel = onDragCancel,
            )
            controller.attach()
            onDispose { controller.detach() }
        }
        onClick {
            if (dragged) dragged = false else onClick()
        }
    }) {
        Div({
            classes(
                "h-1.5", "w-16", "rounded-full", "bg-slate-500", "transition-colors",
                "group-hover:bg-slate-300", "group-active:bg-slate-200",
            )
        })
    }
}

private class MobileDrawerPointerController(
    private val element: HTMLElement,
    expanded: Boolean,
    private val onDragStart: () -> Unit,
    private val onDrag: (Double) -> Unit,
    private val onDragEnd: (Double) -> Unit,
    private val onDragCancel: () -> Unit,
) {
    private var activePointerId: Int? = null
    private var moved = false
    private var startY = 0.0
    private var startHeight = 0.0
    private var lastY = 0.0
    private var lastTime = 0.0
    private var velocity = 0.0
    private val velocitySamples = mutableListOf<Double>()
    private val fallbackHeight = if (expanded) DEFAULT_DRAWER_HEIGHT else COLLAPSED_HEIGHT

    private val pointerDown = EventListener(::handlePointerDown)
    private val pointerMove = EventListener(::handlePointerMove)
    private val pointerUp = EventListener(::handlePointerUp)
    private val pointerCancel = EventListener(::handlePointerCancel)

    fun attach() {
        element.addEventListener("pointerdown", pointerDown)
        window.addEventListener("pointermove", pointerMove)
        window.addEventListener("pointerup", pointerUp)
        window.addEventListener("pointercancel", pointerCancel)
    }

    fun detach() {
        element.removeEventListener("pointerdown", pointerDown)
        window.removeEventListener("pointermove", pointerMove)
        window.removeEventListener("pointerup", pointerUp)
        window.removeEventListener("pointercancel", pointerCancel)
    }

    private fun handlePointerDown(event: Event) {
        if (activePointerId != null) return

        val mouseEvent = event as MouseEvent
        activePointerId = pointerId(event)
        moved = false
        startY = mouseEvent.clientY.toDouble()
        lastY = startY
        lastTime = mouseEvent.timeStamp.toDouble()
        velocity = 0.0
        velocitySamples.clear()
        startHeight = currentHeight()
    }

    private fun handlePointerMove(event: Event) {
        if (activePointerId != pointerId(event)) return

        val mouseEvent = event as MouseEvent
        val currentY = mouseEvent.clientY.toDouble()
        val currentTime = mouseEvent.timeStamp.toDouble()
        updateVelocity(currentY, currentTime)
        val deltaY = startY - currentY
        if (!moved && kotlin.math.abs(deltaY) >= 4.0) {
            moved = true
            onDragStart()
        }
        if (moved) event.preventDefault()
        if (moved && window.innerHeight > 0) {
            onDrag(startHeight + deltaY / window.innerHeight * 100.0)
        }
    }

    private fun handlePointerUp(event: Event) {
        if (activePointerId != pointerId(event)) return
        activePointerId = null
        if (moved) onDragEnd(velocity)
    }

    private fun handlePointerCancel(event: Event) {
        if (activePointerId != pointerId(event)) return
        activePointerId = null
        if (moved) onDragEnd(0.0) else onDragCancel()
    }

    private fun currentHeight(): Double {
        if (window.innerHeight <= 0) return fallbackHeight
        return (element.parentElement as? HTMLElement)
            ?.let { it.getBoundingClientRect().height / window.innerHeight * 100.0 }
            ?: fallbackHeight
    }

    private fun updateVelocity(currentY: Double, currentTime: Double) {
        val elapsed = currentTime - lastTime
        if (elapsed > 0.0) {
            velocitySamples.add((lastY - currentY) / elapsed)
            if (velocitySamples.size > MAX_VELOCITY_SAMPLES) velocitySamples.removeAt(0)
            velocity = velocitySamples.average()
        }
        lastY = currentY
        lastTime = currentTime
    }

    private fun pointerId(event: Event) = event.asDynamic().pointerId as Int
}
