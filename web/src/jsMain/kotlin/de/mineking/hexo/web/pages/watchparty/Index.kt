package de.mineking.hexo.web.pages.watchparty

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.navigation.BasePath
import com.varabyte.kobweb.silk.components.icons.lucide.LucideArrowRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEyeOff
import com.varabyte.kobweb.silk.components.icons.lucide.LucidePlus
import com.varabyte.kobweb.silk.components.icons.lucide.LucideUsers
import com.varabyte.kobweb.silk.components.icons.lucide.LucideWifi
import de.mineking.hexo.watchparty.model.WatchPartyId
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.LoadingIndicator
import de.mineking.hexo.web.components.LoadingIndicatorSize
import de.mineking.hexo.web.components.controls.CopyButton
import de.mineking.hexo.web.components.controls.TextInput
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.components.navigation.PageHero
import de.mineking.hexo.web.components.navigation.PageHeroAccent
import de.mineking.hexo.web.components.solidButtonClasses
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.rememberWatchPartyController
import kotlinx.browser.window
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.InputType
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H2
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text

private val watchPartyActionBaseClasses = listOf(
    "inline-flex", "w-full", "items-center", "justify-center", "rounded-lg", "border", "px-4", "py-3", "font-semibold", "text-nowrap", "transition",
)

private enum class WatchPartyPanelAccent(
    val borderClass: String,
    val gradientClass: String,
    val iconBorderClass: String,
    val iconBackgroundClass: String,
    val iconTextClass: String,
    val eyebrowClass: String,
) {
    Sky("border-sky-400/25", "from-sky-400/5", "border-sky-400/30", "bg-sky-400/10", "text-sky-300", "text-sky-400"),
    Emerald("border-emerald-400/25", "from-emerald-400/5", "border-emerald-400/30", "bg-emerald-400/10", "text-emerald-300", "text-emerald-400"),
}

@InitRoute
fun initWatchPartyHomePage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.WatchPartyHome))
}

@Page
@Composable
fun WatchPartyHomePage() {
    val watchPartyController = rememberWatchPartyController()
    Div({ classes("min-h-0", "flex-1", "overflow-y-auto", "px-4", "pb-12") }) {
        Div({ classes("mx-auto", "w-full", "max-w-4xl", "pt-12", "sm:pt-20") }) {
            if (watchPartyController.hostWatchParty == null) {
                WatchPartyCard()
            } else {
                WatchPartyHostOptions()
            }
        }
    }
}

@Composable
fun WatchPartyHostOptions() {
    val watchPartyController = rememberWatchPartyController()
    val hostSession = watchPartyController.hostWatchParty ?: return
    val link = "${window.location.origin}${BasePath.prependTo("/watchparty/${hostSession.id.value}")}"

    Div({ classes("mx-auto", "w-full", "max-w-2xl") }) {
        WatchPartyHero(
            title = "Host options",
            description = "Manage your invite link and hosting status.",
        )
        Div({ classes("mt-9", "rounded-xl", "border", "border-slate-800", "bg-slate-900/50", "p-4", "sm:p-5") }) {
            WatchPartyCodeSection(hostSession.id.code)
            WatchPartyLinkSection(link)
            StopHostingSection { watchPartyController.closeHost() }
        }
    }
}

@Composable
private fun WatchPartyCodeSection(code: String) {
    var visible by remember { mutableStateOf(false) }

    Div({ classes("w-full") }) {
        Div({ classes("ml-4", "text-xs", "font-semibold", "uppercase", "text-slate-500") }) {
            Text("Watch Party Code")
        }
        Div({
            classes(
                "relative", "mx-1", "mt-3", "flex", "h-[72px]", "items-center", "justify-between", "gap-3",
                "rounded-xl", "border", "border-slate-700/70", "bg-slate-800/40", "px-4", "py-3",
            )
        }) {
            Div({
                classes("w-40", "shrink-0", "flex", "flex-col", "gap-0.5")
                if (visible) classes("invisible")
            }) {
                H2({ classes("font-semibold", "text-xl", "text-slate-200") }) {
                    Text("Hidden")
                }
                P({ classes("text-xs", "text-slate-500") }) {
                    Text("Code is private")
                }
            }
            if (visible) {
                H2({
                    classes(
                        "absolute", "left-1/2", "top-1/2", "w-full", "-translate-x-1/2", "-translate-y-1/2",
                        "px-12", "whitespace-nowrap", "text-center", "font-mono", "text-3xl", "font-bold",
                        "tracking-[0.16em]", "text-slate-200", "sm:text-4xl",
                    )
                }) {
                    Text(code)
                }
            }
            VisibleButton(
                visible = visible,
                onVisibleChange = { visible = it },
                target = "watch party code",
            )
        }
    }
}

@Composable
private fun WatchPartyLinkSection(link: String) {
    var visible by remember { mutableStateOf(false) }

    Div({ classes("mt-12", "flex", "w-full", "flex-col", "gap-2") }) {
        Div({ classes("text-xs", "font-semibold", "uppercase", "text-slate-500") }) {
            Text("Watch Party Link")
        }
        Div({ classes("relative", "w-full") }) {
            TextInput(
                value = link,
                type = InputType.Url,
                readOnly = true,
                monospace = true,
                attrs = {
                    classes("pr-20", "text-ellipsis")
                    if (!visible) style { property("-webkit-text-security", "disc") }
                },
            )
            CopyButton(link, label = "watch party link", rightClass = "right-11")
            VisibleButton(
                visible = visible,
                onVisibleChange = { visible = it },
                target = "watch party link",
            )
        }
    }
}

@Composable
private fun StopHostingSection(onStop: () -> Unit) {
    Div({ classes("mt-5", "flex", "w-full", "flex-col", "gap-2", "border-t", "border-slate-800", "pt-5") }) {
        Button({
            classes(
                "inline-flex", "items-center", "justify-center", "gap-2", "rounded-lg", "border", "px-4", "py-3",
                "font-semibold", "transition",
            )
            solidButtonClasses(Color.Rose, enabled = true)
            onClick { onStop() }
        }) {
            Text("Stop hosting")
        }
        P({ classes("text-sm", "leading-relaxed", "text-slate-500") }) {
            Text(
                "This only stops hosting from this browser. " +
                    "Active subscribers will not be kicked from the watch party.",
            )
        }
    }
}

@Composable
private fun VisibleButton(
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    target: String = "watch party code",
    absolute: Boolean = true,
) {
    Button({
        attr("aria-label", if (visible) "Hide $target" else "Show $target")
        if (absolute) {
            classes("absolute", "right-2", "top-1/2", "-translate-y-1/2")
        }
        classes(
            "grid", "size-8", "shrink-0", "place-items-center",
            "rounded-md", "border", "border-transparent", "text-slate-400", "transition", "cursor-pointer",
            "hover:bg-slate-800", "hover:text-slate-100",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
        )
        onClick { onVisibleChange(!visible) }
    }) {
        if (visible) {
            LucideEyeOff(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        } else {
            LucideEye(Modifier.ariaHidden().attrsModifier {
                classes("size-4")
            })
        }
    }
}

@Composable
private fun WatchPartyCard() {
    WatchPartyHero(
        title = "Watch together",
        description = "Share a board in real time. Everyone follows the same game, move, highlights, and sandbox position.",
    )

    Div({ classes("mx-auto", "mt-9", "grid", "w-full", "max-w-4xl", "items-stretch", "gap-4", "md:grid-cols-2") }) {
        JoinWatchPartyPanel()
        HostWatchPartyPanel()
    }
}

@Composable
internal fun WatchPartyHero(title: String, description: String) {
    PageHero(
        eyebrow = "Live board sync",
        title = title,
        description = description,
        accent = PageHeroAccent.Emerald,
    ) {
        LucideWifi(Modifier.ariaHidden().attrsModifier { classes("size-8") })
    }
}

@Composable
private fun JoinWatchPartyPanel() {
    WatchPartyOptionPanel(
        eyebrow = "Have an invite?",
        title = "Join a watch party",
        description = "Enter the 6-character code shared by the host to start watching.",
        accent = WatchPartyPanelAccent.Sky,
        icon = { LucideUsers(Modifier.ariaHidden().attrsModifier { classes("size-5") }) },
    ) {
        JoinSessionInput()
    }
}

@Composable
private fun HostWatchPartyPanel() {
    val watchPartyController = rememberWatchPartyController()
    val coroutineScope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }

    WatchPartyOptionPanel(
        eyebrow = "Create your own",
        title = "Host a watch party",
        description = "Create a private link, then open any session, game, or sandbox to share it live.",
        accent = WatchPartyPanelAccent.Emerald,
        icon = { LucidePlus(Modifier.ariaHidden().attrsModifier { classes("size-5") }) },
    ) {
        CreateWatchPartyButton(loading) {
            loading = true
            coroutineScope.launch {
                try {
                    watchPartyController.startHost()
                } finally {
                    loading = false
                }
            }
        }
    }
}

@Composable
private fun WatchPartyOptionPanel(
    eyebrow: String,
    title: String,
    description: String,
    accent: WatchPartyPanelAccent,
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Div({
        classes(
            "flex", "min-w-0", "flex-col", "gap-4", "rounded-2xl", "border", accent.borderClass,
            "bg-gradient-to-br", accent.gradientClass, "to-slate-900/60", "p-4", "text-left", "shadow-lg", "shadow-black/10", "sm:p-5",
        )
    }) {
        Div({ classes("flex", "items-start", "gap-3") }) {
            Div({
                classes(
                    "grid", "size-10", "shrink-0", "place-items-center", "rounded-xl", "border", accent.iconBorderClass,
                    accent.iconBackgroundClass, accent.iconTextClass,
                )
            }) { icon() }
            Div({ classes("min-w-0") }) {
                P({ classes("text-xs", "font-bold", "uppercase", "tracking-wider", accent.eyebrowClass) }) { Text(eyebrow) }
                H2({ classes("mt-1", "text-xl", "font-bold", "text-slate-100") }) { Text(title) }
            }
        }
        P({ classes("text-sm", "leading-relaxed", "text-slate-400") }) { Text(description) }
        content()
    }
}

@Composable
private fun CreateWatchPartyButton(loading: Boolean, onClick: () -> Unit) {
    Button({
        classes(watchPartyActionBaseClasses)
        classes("group", "mt-auto", "gap-2")
        if (loading) disabled()
        solidButtonClasses(Color.Emerald, enabled = !loading)
        onClick { if (!loading) onClick() }
    }) {
        if (loading) {
            LoadingIndicator(LoadingIndicatorSize.Small)
            Text("Creating...")
        } else {
            LucidePlus(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0")
            })
            Text("Create watch party")
        }
    }
}

@Composable
private fun JoinSessionInput() {
    var code by remember { mutableStateOf("") }
    val valid = remember(code) { code.length == WatchPartyId.CODE_LENGTH }
    var visible by remember { mutableStateOf(false) }

    Div({ classes("mt-auto", "flex", "w-full", "flex-col", "gap-3") }) {
        Div({ classes("relative", "w-full") }) {
            TextInput(
                value = code,
                onValueChange = { value ->
                    code = value.lowercase()
                        .filter { it in 'a'..'z' || it in '0'..'9' }
                        .take(WatchPartyId.CODE_LENGTH)
                },
                valid = valid,
                placeholder = "6-character code",
                attrs = {
                    classes("pr-12")
                    if (!visible) style { property("-webkit-text-security", "disc") }
                },
            )
            VisibleButton(visible = visible, onVisibleChange = { visible = it })
        }
        Anchor(AppRoute.WatchParty(WatchPartyId.fromCode(code)), {
            classes(watchPartyActionBaseClasses)
            classes("group", "gap-2.5")
            solidButtonClasses(Color.Sky, enabled = valid)
            if (!valid) {
                attr("aria-disabled", "true")
                classes("pointer-events-none")
            }
        }) {
            Span({ classes("whitespace-nowrap", "font-semibold") }) {
                Text("Join watch party")
            }
            LucideArrowRight(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0", "transition-transform", "duration-200")
                if (valid) classes("group-hover:translate-x-0.5")
            })
        }
    }
}
