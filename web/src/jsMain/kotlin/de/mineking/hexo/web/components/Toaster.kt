package de.mineking.hexo.web.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCheck
import com.varabyte.kobweb.silk.components.icons.lucide.LucideCircleAlert
import com.varabyte.kobweb.silk.components.icons.lucide.LucideInfo
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTriangleAlert
import com.varabyte.kobweb.silk.components.icons.lucide.LucideX
import kotlinx.coroutines.delay
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

enum class ToastKind { Info, Success, Warning, Error }

class Toast internal constructor(
    val message: String,
    val kind: ToastKind,
    val duration: Duration?,
    val key: String?,
    private val onDismiss: (Toast) -> Unit,
) {
    fun dismiss() {
        onDismiss(this)
    }
}

/** App-scoped notifications; an optional key replaces an existing notification instead of stacking it. */
class Toaster {
    private val notifications = mutableStateListOf<Toast>()
    val toasts: List<Toast> get() = notifications.toList()

    @IgnorableReturnValue
    fun show(
        message: String,
        kind: ToastKind = ToastKind.Info,
        duration: Duration? = 10.seconds,
        key: String? = null,
    ): Toast {
        require(duration == null || duration > Duration.ZERO) { "Toast duration must be positive" }
        if (key != null) notifications.removeAll { it.key == key }
        val toast = Toast(message, kind, duration, key) { notifications.remove(it) }

        notifications += toast
        while (notifications.size > 5) notifications.removeFirst()

        return toast
    }

    fun clear() {
        notifications.clear()
    }
}

private val LocalToaster = staticCompositionLocalOf<Toaster> { error("ToasterProvider is missing") }

@Composable
fun rememberToaster(): Toaster = LocalToaster.current

@Composable
fun ToasterProvider(content: @Composable () -> Unit) {
    val toaster = remember { Toaster() }
    CompositionLocalProvider(LocalToaster provides toaster) {
        content()
        ToastHost(toaster)
    }
}

@Composable
private fun ToastHost(toaster: Toaster) {
    Div({
        classes(
            "pointer-events-none", "fixed", "inset-x-3", "bottom-3", "z-[100]", "flex", "flex-col", "gap-3",
            "sm:inset-x-auto", "sm:bottom-6", "sm:right-6", "sm:w-[25rem]",
        )
        attr("aria-live", "polite")
        attr("aria-relevant", "additions text")
        attr("aria-label", "Notifications")
    }) {
        toaster.toasts.forEach { toast ->
            key(toast) { ToastCard(toast) }
        }
    }
}

@Composable
private fun ToastCard(toast: Toast) {
    var hovered by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(toast, hovered, focused) {
        if (!hovered && !focused) {
            toast.duration?.let {
                delay(it)
                toast.dismiss()
            }
        }
    }
    Div({
        onMouseEnter { hovered = true }
        onMouseLeave { hovered = false }
        onFocusIn { focused = true }
        onFocusOut { focused = false }
        classes(
            "pointer-events-auto", "relative", "flex", "items-start", "gap-3", "overflow-hidden",
            "rounded-2xl", "border", "border-slate-700/70", "bg-slate-900/95", "p-4",
            "shadow-2xl", "shadow-black/30", "backdrop-blur-xl",
        )
        attr("aria-atomic", "true")
    }) {
        ToastAccent(toast.kind)
        Div({ classes("min-w-0", "flex-1", "pt-0.5") }) {
            ToastTitle(toast.kind)
            Div({ classes("mt-1", "break-words", "text-sm", "leading-relaxed", "text-slate-300") }) {
                Text(toast.message)
            }
        }
        ToastDismissButton(toast)
    }
}

@Composable
private fun ToastAccent(kind: ToastKind) {
    Div({
        classes("absolute", "inset-y-0", "left-0", "w-1")
        classes(when (kind) {
            ToastKind.Info -> "bg-sky-400"
            ToastKind.Success -> "bg-emerald-400"
            ToastKind.Warning -> "bg-amber-400"
            ToastKind.Error -> "bg-rose-400"
        })
    })
}

@Composable
private fun ToastTitle(kind: ToastKind) {
    Div({ classes("flex", "items-center", "gap-2", "text-base", "font-semibold", "text-slate-100") }) {
        ToastIcon(kind)
        Text(when (kind) {
            ToastKind.Info -> "Information"
            ToastKind.Success -> "Success"
            ToastKind.Warning -> "Attention needed"
            ToastKind.Error -> "Error"
        })
    }
}

@Composable
private fun ToastIcon(kind: ToastKind) {
    Span({
        classes("grid", "size-8", "shrink-0", "place-items-center", "rounded-xl", "border")
        classes(when (kind) {
            ToastKind.Info -> listOf("border-sky-400/20", "bg-sky-400/10", "text-sky-300")
            ToastKind.Success -> listOf("border-emerald-400/20", "bg-emerald-400/10", "text-emerald-300")
            ToastKind.Warning -> listOf("border-amber-400/20", "bg-amber-400/10", "text-amber-300")
            ToastKind.Error -> listOf("border-rose-400/20", "bg-rose-400/10", "text-rose-300")
        })
    }) {
        val iconModifier = Modifier.ariaHidden().attrsModifier { classes("size-4") }
        when (kind) {
            ToastKind.Info -> LucideInfo(iconModifier)
            ToastKind.Success -> LucideCheck(iconModifier)
            ToastKind.Warning -> LucideTriangleAlert(iconModifier)
            ToastKind.Error -> LucideCircleAlert(iconModifier)
        }
    }
}

@Composable
private fun ToastDismissButton(toast: Toast) {
    Button({
        attr("type", "button")
        attr("aria-label", "Dismiss notification")
        classes(
            "-mr-1", "-mt-1", "grid", "size-8", "shrink-0", "place-items-center", "rounded-lg",
            "text-slate-500", "transition-colors", "hover:bg-slate-800", "hover:text-slate-100",
            "focus-visible:outline", "focus-visible:outline-2", "focus-visible:outline-offset-2",
            "focus-visible:outline-slate-400",
        )
        onClick { toast.dismiss() }
    }) {
        LucideX(Modifier.ariaHidden().attrsModifier { classes("size-4") })
    }
}
