@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.web.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.PageContext
import com.varabyte.kobweb.core.data.getValue
import com.varabyte.kobweb.core.layout.Layout
import com.varabyte.kobweb.navigation.BasePath
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideFlaskConical
import com.varabyte.kobweb.silk.components.icons.lucide.LucideHistory
import com.varabyte.kobweb.silk.components.icons.lucide.LucideMonitor
import com.varabyte.kobweb.silk.components.icons.lucide.LucideSettings
import com.varabyte.kobweb.silk.components.icons.lucide.LucideUserRound
import com.varabyte.kobweb.silk.components.icons.lucide.LucideWifi
import com.varabyte.kobweb.silk.components.icons.lucide.LucideX
import de.mineking.hexo.web.components.LoadingIndicator
import de.mineking.hexo.web.components.LoadingIndicatorSize
import de.mineking.hexo.web.components.controls.Dialog
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.icons.GitHubIcon
import de.mineking.hexo.web.map
import de.mineking.hexo.web.pages.watchparty.WatchPartyHostOptions
import de.mineking.hexo.web.rememberQueryParameter
import de.mineking.hexo.web.rememberSoundPlayer
import de.mineking.hexo.web.rememberWatchPartyController
import de.mineking.hexo.web.settings.SettingsView
import kotlinx.browser.window
import org.jetbrains.compose.web.attributes.ATarget
import org.jetbrains.compose.web.attributes.target
import org.jetbrains.compose.web.dom.A
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Header
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.Main
import org.jetbrains.compose.web.dom.Nav
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.events.EventListener
import org.w3c.dom.events.KeyboardEvent
import org.w3c.dom.events.MouseEvent
import kotlin.math.abs

private const val GITHUB_URL = "https://github.com/MineKing9534/HeXO-Renderer"

enum class PageStyle(val containerClasses: List<String>) {
    Default(listOf("p-3", "md:p-6")),
    Raw(emptyList()),
}

data class PageData(
    val route: AppRoute?,
    val style: PageStyle = PageStyle.Default,
)

class AppLayout(
    fullscreen: MutableState<Boolean>,
    supportsFullScreen: MutableState<Boolean>,
    pageStyle: MutableState<PageStyle>,
) {
    var fullscreen by fullscreen
    var supportsFullScreen by supportsFullScreen
    var pageStyle by pageStyle
}

private val LocalAppLayout = staticCompositionLocalOf<AppLayout> { error("layout not defined") }

@Composable
fun rememberAppLayout() = LocalAppLayout.current

@Layout
@Composable
fun AppLayout(ctx: PageContext, content: @Composable () -> Unit) {
    val data = ctx.data.getValue<PageData>()
    val fullscreenParameter = rememberQueryParameter("fullscreen").map(
        transform = { it == "true" || it == "" },
        transformBack = { if (it) "" else null },
    )

    val layout = remember(ctx.route.path, fullscreenParameter) {
        AppLayout(
            fullscreen = fullscreenParameter,
            supportsFullScreen = mutableStateOf(false),
            pageStyle = mutableStateOf(data.style),
        )
    }

    val soundPlayer = rememberSoundPlayer()
    DisposableEffect(soundPlayer) {
        val unlockAudio = EventListener { soundPlayer.unlock() }
        window.addEventListener("pointerdown", unlockAudio, true)
        onDispose { window.removeEventListener("pointerdown", unlockAudio, true) }
    }

    val fullscreen = layout.fullscreen && layout.supportsFullScreen
    var watchPartyOptionsOpen by remember { mutableStateOf(false) }
    var mobileNavigationOpen by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen) {
        if (fullscreen) mobileNavigationOpen = false
    }

    Div({ classes("flex", "h-full", "w-full", "flex-col", "overflow-hidden", "select-none") }) {
        if (!fullscreen) {
            NavBar(
                activePage = data.route,
                mobileNavigationOpen = mobileNavigationOpen,
                onOpenMobileNavigation = { mobileNavigationOpen = true },
                onCloseMobileNavigation = { mobileNavigationOpen = false },
                onOpenWatchPartyOptions = { watchPartyOptionsOpen = true },
            )
        }

        Main({
            classes("min-h-0", "flex-1", "overflow-hidden")
            classes(layout.pageStyle.containerClasses)
        }) {
            Div({
                classes("mx-auto", "flex", "w-full", "flex-col", "h-full", "min-h-0", "overflow-hidden")
            }) {
                CompositionLocalProvider(LocalAppLayout provides layout) {
                    content()
                }
            }
        }

        if (!fullscreen) {
            AppFooter()
        }

        WatchPartyOptionsDialog(watchPartyOptionsOpen) { watchPartyOptionsOpen = false }

        if (!fullscreen && mobileNavigationOpen) {
            MobileNavigationDrawer(data.route?.navBarEntry) { mobileNavigationOpen = false }
        }
    }
}

@Composable
private fun WatchPartyOptionsDialog(open: Boolean, onClose: () -> Unit) {
    val controller = rememberWatchPartyController()
    LaunchedEffect(controller.hostWatchParty) { onClose() }

    if (open) {
        Dialog(title = null, onClose = onClose) {
            WatchPartyHostOptions()
        }
    }
}

@Composable
private fun NavBar(
    activePage: AppRoute?,
    mobileNavigationOpen: Boolean,
    onOpenMobileNavigation: () -> Unit,
    onCloseMobileNavigation: () -> Unit,
    onOpenWatchPartyOptions: () -> Unit,
) {
    Header({
        classes(
            "relative", "shrink-0", "border-b", "border-slate-800/80", "bg-slate-950/95", "px-3", "py-2",
            "shadow-xl", "shadow-black/15", "md:px-6", "lg:px-8",
        )
    }) {
        MobileNavigationEffects(mobileNavigationOpen, onOpenMobileNavigation, onCloseMobileNavigation)

        Div({
            classes(
                "mx-auto", "grid", "h-14", "w-full", "grid-cols-[minmax(0,1fr)_minmax(144px,1fr)]", "items-center", "gap-x-2",
                "lg:grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)]",
            )
        }) {
            Div({ classes("col-start-1", "row-start-1", "flex", "min-w-0", "items-center", "gap-2") }) {
                AppBrand(mobileNavigationOpen, onOpenMobileNavigation, onCloseMobileNavigation)
            }

            DesktopNavigation(activePage)

            Div({ classes("col-start-2", "row-start-1", "flex", "min-w-0", "lg:col-start-3") }) {
                Div({ classes("flex", "w-full", "min-w-0", "items-center", "justify-end", "gap-3") }) {
                    WatchPartyIndicator(onOpenWatchPartyOptions)
                    AuthenticationControl()
                }
            }
        }
    }
}

@Composable
private fun AppBrand(
    navigationOpen: Boolean,
    onOpenNavigation: () -> Unit,
    onCloseNavigation: () -> Unit,
) {
    Button({
        classes(
            "inline-flex", "min-w-0", "max-w-full", "cursor-pointer", "items-center", "gap-2.5", "rounded-xl",
            "px-2", "py-1.5", "text-left", "transition-colors", "hover:bg-slate-800/30", "focus:outline-none",
            "focus-visible:ring-2", "focus-visible:ring-emerald-400/60", "lg:hidden",
        )
        attr("aria-label", if (navigationOpen) "Close navigation" else "Open navigation")
        attr("aria-expanded", navigationOpen.toString())
        attr("aria-controls", "mobile-navigation-drawer")
        onClick { if (navigationOpen) onCloseNavigation() else onOpenNavigation() }
    }) {
        AppBrandContent()
        Span({
            classes(
                "grid", "size-8", "shrink-0", "place-items-center", "rounded-lg", "border", "border-slate-700/70",
                "bg-slate-900/70", "text-slate-400", "transition-colors", "hover:border-slate-500", "hover:bg-slate-800/80",
                "hover:text-slate-200",
            )
        }) {
            LucideChevronDown(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "transition-transform")
                if (navigationOpen) classes("rotate-180")
            })
        }
    }

    Anchor(AppRoute.SessionList, {
        classes(
            "hidden", "min-w-0", "max-w-full", "items-center", "gap-2.5", "rounded-lg", "px-1", "py-1",
            "transition", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60", "lg:flex",
        )
    }) {
        AppBrandContent()
    }
}

@Composable
private fun AppBrandContent() {
    Span({ classes("flex", "min-w-0", "max-w-full", "flex-1", "items-center", "gap-2.5") }) {
        Span({
            classes(
                "grid", "size-9", "shrink-0", "place-items-center", "rounded-lg", "border",
                "border-emerald-400/30", "bg-emerald-400/10", "shadow-lg", "shadow-emerald-950/30",
            )
        }) {
            Img(BasePath.prependTo("/favicon.png"), "HeXO", { classes("size-full", "object-contain", "p-0.5") })
        }
        Span({ classes("flex", "min-w-0", "max-w-full", "flex-col", "leading-none") }) {
            Span({ classes("block", "max-w-full", "truncate", "text-lg", "font-black", "tracking-tight", "text-slate-50") }) {
                Text("HeXO")
            }
            Span({
                classes(
                    "mt-1", "block", "w-full", "min-w-0", "max-w-full", "truncate", "whitespace-nowrap",
                    "text-[10px]", "font-semibold", "uppercase", "tracking-[0.18em]", "text-emerald-300/70",
                )
            }) {
                Text("Play · Analyze · Connect")
            }
        }
    }
}

@Composable
private fun MobileNavigationEffects(
    open: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    DisposableEffect(open) {
        var startX: Double? = null
        var startY = 0.0
        val pointerDown = EventListener { event ->
            val pointer = event as MouseEvent
            startX = if (!open && pointer.clientX <= 24) pointer.clientX.toDouble() else null
            startY = pointer.clientY.toDouble()
        }
        val pointerUp = EventListener { event ->
            val pointer = event as MouseEvent
            val origin = startX
            startX = null
            if (origin != null && pointer.clientX - origin >= 72 && abs(pointer.clientY - startY) < 64) onOpen()
        }
        val keyDown = EventListener { event ->
            if ((event as? KeyboardEvent)?.key == "Escape") onClose()
        }

        window.addEventListener("pointerdown", pointerDown)
        window.addEventListener("pointerup", pointerUp)
        window.addEventListener("keydown", keyDown)
        onDispose {
            window.removeEventListener("pointerdown", pointerDown)
            window.removeEventListener("pointerup", pointerUp)
            window.removeEventListener("keydown", keyDown)
        }
    }
}

@Composable
private fun MobileNavigationDrawer(activeEntry: NavBarEntry?, onClose: () -> Unit) {
    Div({ classes("fixed", "inset-0", "z-[200]", "lg:hidden") }) {
        Button({
            classes("absolute", "inset-0", "cursor-default", "bg-slate-950/65", "backdrop-blur-[2px]")
            attr("aria-label", "Close navigation menu")
            onClick { onClose() }
        })

        Nav({
            classes(
                "absolute", "inset-y-0", "left-0", "flex", "w-72", "max-w-[85vw]", "flex-col", "border-r",
                "border-slate-700/70", "bg-slate-950", "px-4", "pb-5", "pt-5", "shadow-2xl", "shadow-black/50",
            )
            attr("id", "mobile-navigation-drawer")
            attr("aria-label", "Primary navigation")
        }) {
            Div({ classes("flex", "items-center", "justify-between", "border-b", "border-slate-800", "pb-5") }) {
                Div({ classes("flex", "items-center", "gap-3") }) {
                    Span({
                        classes(
                            "grid", "size-10", "place-items-center", "rounded-xl", "border", "border-emerald-400/30",
                            "bg-emerald-400/10", "shadow-lg", "shadow-emerald-950/30",
                        )
                    }) {
                        Img(BasePath.prependTo("/favicon.png"), "HeXO", { classes("size-full", "object-contain", "p-0.5") })
                    }
                    Span({ classes("text-xl", "font-black", "tracking-tight", "text-slate-50") }) { Text("HeXO") }
                }
                Button({
                    classes(
                        "grid", "size-9", "place-items-center", "rounded-lg", "border", "border-slate-700/60",
                        "text-slate-400", "transition", "hover:bg-slate-800", "hover:text-slate-100",
                        "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
                    )
                    attr("aria-label", "Close navigation menu")
                    onClick { onClose() }
                }) {
                    LucideX(Modifier.ariaHidden().attrsModifier { classes("size-4") })
                }
            }

            Span({ classes("mb-3", "mt-6", "text-[10px]", "font-bold", "uppercase", "tracking-[0.18em]", "text-slate-500") }) {
                Text("Navigation")
            }
            NavBarEntry.entries.forEach { entry ->
                MobileNavLink(entry, activeEntry == entry, onClose)
            }
        }
    }
}

@Composable
private fun MobileNavLink(entry: NavBarEntry, active: Boolean, onNavigate: () -> Unit) {
    Anchor(entry.route, {
        classes(
            "mb-1", "flex", "w-full", "items-center", "gap-3", "rounded-xl", "border", "px-3", "py-3",
            "text-sm", "font-semibold", "transition",
        )
        if (active) {
            classes("border-emerald-400/25", "bg-emerald-400/10", "text-emerald-100")
            attr("aria-current", "page")
        } else {
            classes("border-transparent", "text-slate-300", "hover:bg-slate-800/70", "hover:text-slate-100")
        }
        onClick { onNavigate() }
    }) {
        Span({
            classes(
                "grid", "size-8", "shrink-0", "place-items-center", "rounded-lg", "border", "text-xs", "font-bold",
                if (active) "border-emerald-400/30" else "border-slate-700/70",
                if (active) "bg-emerald-400/10" else "bg-slate-900/70",
            )
        }) {
            NavBarEntryIcon(entry)
        }
        Text(entry.label)
    }
}

@Composable
private fun NavBarEntryIcon(entry: NavBarEntry) {
    val modifier = Modifier.ariaHidden().attrsModifier { classes("size-4", "shrink-0") }
    when (entry) {
        NavBarEntry.Sessions -> LucideMonitor(modifier)
        NavBarEntry.History -> LucideHistory(modifier)
        NavBarEntry.Profiles -> LucideUserRound(modifier)
        NavBarEntry.Sandbox -> LucideFlaskConical(modifier)
        NavBarEntry.WatchParty -> LucideWifi(modifier)
    }
}

@Composable
private fun DesktopNavigation(activePage: AppRoute?) {
    Nav({
        classes(
            "col-start-2", "row-start-1", "hidden", "h-12", "items-center", "gap-1.5", "rounded-xl", "border",
            "border-slate-700/60", "bg-slate-900/85", "p-1.5", "shadow-xl", "shadow-black/25", "lg:flex",
        )
    }) {
        NavBarEntry.entries.forEach {
            NavLink(it.label, it.route, activePage?.navBarEntry == it)
        }
    }
}

@Composable
private fun WatchPartyIndicator(onOpenHostOptions: () -> Unit) {
    val watchPartyController = rememberWatchPartyController()
    val watchParty = watchPartyController.currentWatchParty ?: return
    val connected by watchParty.connected.collectAsState()

    if (watchPartyController.hostWatchParty != null) {
        SessionHostIndicatorButton(connected, onClick = onOpenHostOptions)
        return
    }

    SessionSubscriptionIndicator(connected)
}

@Composable
private fun SessionSubscriptionIndicator(connected: Boolean) {
    Div({
        classes(
            "inline-flex", "h-12", "min-w-0", "max-w-72", "flex-1", "items-center", "gap-2.5", "rounded-xl",
            "border", "border-sky-400/25", "bg-slate-900/90", "px-1.5", "pr-3", "text-left", "text-sky-100",
            "shadow-sm", "shadow-slate-950/40",
        )
        attr("role", "status")
        attr("aria-label", if (connected) "Watching watch party. Live sync enabled." else "Reconnecting to watch party.")
    }) {
        WatchPartyIndicatorContent(WatchPartyIndicatorStyle.Subscriber, connected)
    }
}

@Composable
private fun SessionHostIndicatorButton(connected: Boolean, onClick: () -> Unit) {
    Button({
        classes(
            "inline-flex", "h-12", "min-w-[5.25rem]", "max-w-72", "flex-1", "items-center", "gap-2.5", "rounded-xl",
            "border", "border-emerald-400/40", "bg-emerald-500/10", "px-1.5", "pr-3", "text-left", "text-emerald-100",
            "shadow-sm", "shadow-slate-950/40", "cursor-pointer", "transition-colors", "hover:border-emerald-300/55",
            "hover:bg-emerald-500/15",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
        )
        attr(
            "aria-label",
            if (connected) "Open watch party host options. Connected." else "Open watch party host options. Reconnecting.",
        )

        onClick { onClick() }
    }) {
        WatchPartyIndicatorContent(WatchPartyIndicatorStyle.Host, connected)

        LucideChevronRight(Modifier.ariaHidden().attrsModifier {
            classes("size-4", "shrink-0", "text-emerald-300/70")
        })
    }
}

private enum class WatchPartyIndicatorStyle(
    val iconClasses: List<String>,
    val statusClass: String,
    val spinnerClass: String,
    val titleClass: String,
    val subtitleClass: String,
    val title: String,
    val subtitle: String,
) {
    Host(
        iconClasses = listOf("border-emerald-400/40", "text-emerald-300"),
        statusClass = "bg-emerald-400",
        spinnerClass = "border-t-emerald-400!",
        titleClass = "text-emerald-100",
        subtitleClass = "text-emerald-300/70",
        title = "Hosting watch party",
        subtitle = "Host controls",
    ),
    Subscriber(
        iconClasses = listOf("border-sky-400/40", "text-sky-300"),
        statusClass = "bg-sky-300",
        spinnerClass = "border-t-sky-300!",
        titleClass = "text-sky-100",
        subtitleClass = "text-sky-300/70",
        title = "Watching watch party",
        subtitle = "Live sync enabled",
    ),
}

@Composable
private fun WatchPartyIndicatorContent(style: WatchPartyIndicatorStyle, connected: Boolean) {
    Span({
        classes(
            "relative", "grid", "size-9", "shrink-0", "place-items-center", "rounded-lg", "border",
            "bg-slate-950/70", "shadow-inner", "transition",
        )

        classes(style.iconClasses)
    }) {
        Span({
            classes(
                "absolute", "-right-0.5", "-top-0.5", "size-2.5", "rounded-full", "border",
                "border-slate-950", if (connected) style.statusClass else "bg-amber-400",
            )
        })
        if (!connected) {
            LoadingIndicator(LoadingIndicatorSize.Tiny) { classes(style.spinnerClass) }
        } else {
            LucideWifi(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0")
            })
        }
    }

    Span({ classes("flex", "min-w-0", "flex-1", "flex-col", "leading-tight") }) {
        Span({ classes("block", "truncate", "text-sm", "font-bold", style.titleClass) }) {
            Text(if (!connected) "Reconnecting watch party" else style.title)
        }
        Span({ classes("block", "truncate", "text-[11px]", "font-medium", style.subtitleClass) }) {
            Text(if (!connected) "Connection interrupted" else style.subtitle)
        }
    }
}

@Composable
private fun SettingsButton() {
    var dialogOpen by remember { mutableStateOf(false) }

    Button({
        attr("aria-label", "Open settings dialog")
        onClick { dialogOpen = true }
        classes(
            "inline-flex", "items-center", "gap-1.5", "rounded-md", "border", "border-slate-800",
            "bg-slate-900/60", "px-2.5", "py-1.5", "font-semibold", "text-slate-300", "transition",
            "hover:border-slate-600", "hover:bg-slate-800", "hover:text-slate-100",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60", "cursor-pointer",
        )
    }) {
        LucideSettings(Modifier.ariaHidden().attrsModifier {
            classes("size-4", "shrink-0")
        })
        Span({ classes("hidden", "sm:inline") }) {
            Text("Settings")
        }
    }

    if (dialogOpen) {
        Dialog(
            title = "Settings",
            supportingText = "Customize boards, analysis and sound.",
            onClose = { dialogOpen = false },
        ) {
            SettingsView()
        }
    }
}

@Composable
private fun AppFooter() {
    Div({
        classes(
            "shrink-0", "border-t", "border-slate-800/80", "bg-slate-950/95", "px-3", "py-2",
            "text-xs", "text-slate-500", "md:px-6", "lg:px-8",
        )
    }) {
        Div({
            classes("mx-auto", "flex", "w-full", "items-center", "justify-between", "gap-2", "sm:gap-3")
        }) {
            Span({ classes("min-w-0", "truncate") }) {
                Span({ classes("sm:hidden") }) { Text("© 2026 MineKing") }
                Span({ classes("hidden", "sm:inline") }) { Text("Copyright © 2026 MineKing") }
            }

            Span({ classes("flex", "gap-2") }) {
                SettingsButton()

                A(GITHUB_URL, {
                    target(ATarget.Blank)
                    attr("rel", "noreferrer noopener")
                    attr("aria-label", "Open GitHub repository")
                    classes(
                        "inline-flex", "items-center", "gap-1.5", "rounded-md", "border", "border-slate-800",
                        "bg-slate-900/60", "px-2.5", "py-1.5", "font-semibold", "text-slate-300", "transition",
                        "hover:border-slate-600", "hover:bg-slate-800", "hover:text-slate-100",
                        "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
                    )
                }) {
                    GitHubIcon {
                        classes("size-4", "shrink-0")
                    }
                    Span({ classes("hidden", "sm:inline") }) {
                        Text("GitHub")
                    }
                }
            }
        }
    }
}

@Composable
private fun NavLink(label: String, route: AppRoute, active: Boolean) {
    Anchor(route, {
        classes(
            "inline-flex", "items-center", "justify-center", "rounded-lg", "border", "px-3", "py-2",
            "text-[11px]", "font-bold",
            "uppercase", "tracking-wider", "transition-all", "focus:outline-none", "focus-visible:ring-2",
            "focus-visible:ring-emerald-400/60", "md:px-4", "md:text-xs",
        )
        if (active) {
            classes(
                "border-white/10", "bg-slate-800", "text-slate-50", "shadow-md", "shadow-black/20",
            )
        } else {
            classes("border-transparent", "text-slate-500", "hover:bg-slate-800/60", "hover:text-slate-200")
        }
    }) {
        Span({ classes("whitespace-nowrap") }) {
            Text(label)
        }
    }
}
