package de.mineking.hexo.web.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaLabel
import com.varabyte.kobweb.compose.css.role
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.navigation.BasePath
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import com.varabyte.kobweb.silk.components.icons.lucide.LucideLogOut
import com.varabyte.kobweb.silk.components.icons.lucide.LucideTriangleAlert
import com.varabyte.kobweb.silk.components.icons.lucide.LucideUserRound
import de.mineking.hexo.discord.oauth2.model.OAuth2Flow
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.web.components.LoadingIndicator
import de.mineking.hexo.web.components.LoadingIndicatorSize
import de.mineking.hexo.web.components.Tooltip
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.icons.DiscordIcon
import de.mineking.hexo.web.rememberAuthenticationController
import de.mineking.hexo.web.rememberDiscordOAuth2Client
import de.mineking.hexo.web.rememberHmdRepositories
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.Node
import org.w3c.dom.events.EventListener

@Composable
fun AuthenticationControl() {
    val profileRepository = rememberHmdRepositories()?.profileRepository
    val coroutineScope = rememberCoroutineScope()

    val state = profileRepository?.currentProfile?.collectAsState()

    when (val state = state?.value ?: EntityState.Loading) {
        is EntityState.Loading -> LoadingState()
        is EntityState.Error -> LogInButton()
        is EntityState.Failed -> FailedState()
        is EntityState.Data -> LoggedInState(state.value, coroutineScope)
    }
}

@Composable
private fun LoggedInState(profile: Profile, coroutineScope: CoroutineScope) {
    var accountMenuOpen by remember(profile.id) { mutableStateOf(false) }

    Div({
        classes("relative", "shrink-0")
        onKeyDown { if (it.key == "Escape") accountMenuOpen = false }
        ref { element ->
            val pointerDown = EventListener { event ->
                val target = event.target
                if (target !is Node || !element.contains(target)) accountMenuOpen = false
            }

            document.addEventListener("pointerdown", pointerDown)
            onDispose { document.removeEventListener("pointerdown", pointerDown) }
        }
    }) {
        AccountMenuButton(profile, accountMenuOpen) { accountMenuOpen = !accountMenuOpen }
        if (accountMenuOpen) AccountMenu(profile, coroutineScope) { accountMenuOpen = false }
    }
}

@Composable
private fun AccountMenuButton(profile: Profile, menuOpen: Boolean, onClick: () -> Unit) {
    Button({
        classes(
            "group", "flex", "h-12", "w-12", "shrink-0", "cursor-pointer", "items-center",
            "justify-center", "gap-0", "rounded-xl", "border", "border-transparent", "bg-transparent", "p-0",
            "text-left", "shadow-none", "xl:h-12", "xl:w-auto", "xl:justify-start", "xl:gap-3",
            "xl:border-slate-700/60", "xl:bg-slate-900/80", "xl:px-2", "xl:py-0", "xl:pr-3", "xl:shadow-sm",
            "xl:shadow-black/20", "transition", "xl:hover:border-slate-600", "xl:hover:bg-slate-800/80",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
        )
        if (menuOpen) classes("xl:border-slate-500", "xl:bg-slate-800/80")
        attr("type", "button")
        attr("aria-label", "Account menu for ${profile.displayName}")
        attr("aria-expanded", menuOpen.toString())
        attr("aria-haspopup", "menu")
        onClick { onClick() }
    }) {
        Span({ classes("relative", "shrink-0") }) {
            ProfileAvatar(profile, compact = true)
            Span({
                classes("absolute", "-bottom-0", "-right-0", "size-2", "rounded-full", "bg-emerald-400", "ring-2", "ring-slate-900")
                attr("aria-hidden", "true")
            })
        }
        Span({
            classes("hidden", "min-w-0", "max-w-28", "flex-1", "leading-tight", "xl:max-w-36", "xl:flex", "xl:flex-col")
        }) {
            Span({ classes("block", "text-[11px]", "font-semibold", "text-slate-300/80") }) { Text("Signed in") }
            Span({ classes("mt-1", "block", "truncate", "text-sm", "font-semibold", "text-slate-100") }) {
                Text(profile.displayName)
            }
        }
        LucideChevronDown(Modifier.ariaHidden().attrsModifier {
            classes("hidden", "size-3.5", "shrink-0", "text-slate-500", "transition-transform", "xl:block")
            if (menuOpen) classes("rotate-180", "text-slate-300")
        })
    }
}

@Composable
private fun AccountMenu(profile: Profile, coroutineScope: CoroutineScope, closeMenu: () -> Unit) {
    Div({
        classes(
            "absolute", "right-0", "top-[calc(100%+0.5rem)]", "z-[60]", "w-64", "max-w-[calc(100vw-2rem)]", "overflow-hidden",
            "rounded-2xl", "border", "border-slate-700/70", "bg-slate-900/95", "shadow-2xl",
            "shadow-black/40", "backdrop-blur-xl", "ring-1", "ring-inset", "ring-white/5",
        )
        attr("role", "menu")
    }) {
        AccountMenuHeader(profile)
        AccountMenuProfileLink(profile, closeMenu)
        LogOutButton(coroutineScope, closeMenu)
    }
}

@Composable
private fun AccountMenuHeader(profile: Profile) {
    Div({ classes("flex", "min-w-0", "items-center", "gap-3", "border-b", "border-slate-700/60", "bg-slate-950/30", "p-3") }) {
        ProfileAvatar(profile, compact = false)
        Span({ classes("min-w-0", "flex-1") }) {
            Span({ classes("block", "truncate", "text-sm", "font-semibold", "text-slate-100") }) {
                Text(profile.displayName)
            }
            Span({ classes("mt-1", "flex", "items-center", "gap-1.5", "text-xs", "text-slate-400") }) {
                DiscordIcon { classes("size-3.5", "shrink-0") }
                Text("Discord account")
            }
        }
    }
}

@Composable
private fun AccountMenuProfileLink(profile: Profile, closeMenu: () -> Unit) {
    Div({ classes("p-1.5") }) {
        Anchor(AppRoute.Profile(profile.id), {
            classes(
                "group", "flex", "w-full", "cursor-pointer", "items-center", "gap-2.5", "rounded-xl", "px-2.5", "py-2",
                "text-left", "text-sm", "font-semibold", "text-slate-300", "transition", "hover:bg-slate-800/80",
                "hover:text-slate-100", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-slate-500/60",
            )
            attr("role", "menuitem")
            onClick { closeMenu() }
        }) {
            Span({
                classes(
                    "grid", "size-7", "shrink-0", "place-items-center", "rounded-lg", "bg-slate-800/80",
                    "ring-1", "ring-inset", "ring-slate-700/70",
                )
            }) {
                LucideUserRound(Modifier.ariaHidden().attrsModifier { classes("size-4", "text-slate-300") })
            }
            Text("My profile")
        }
    }
}

@Composable
private fun ProfileAvatar(profile: Profile, compact: Boolean) {
    Span({
        classes(
            "grid", if (compact) "size-9" else "size-10", "shrink-0", "place-items-center", "overflow-hidden",
            "rounded-full", "bg-slate-800", "ring-1", if (compact) "ring-slate-600/70" else "ring-slate-600",
        )
    }) {
        val image = profile.avatarUrl
        if (image != null) {
            Img(image, "") { classes("size-full", "object-cover") }
        } else {
            Img("https://cdn.discordapp.com/embed/avatars/1.png", "") { classes("size-full", "object-cover") }
        }
    }
}

@Composable
private fun LogOutButton(coroutineScope: CoroutineScope, closeMenu: () -> Unit) {
    val authenticationController = rememberAuthenticationController()
    var loading by remember { mutableStateOf(false) }

    Div({ classes("p-1.5") }) {
        Button({
            classes(
                "group", "flex", "w-full", "cursor-pointer", "items-center", "gap-2.5", "rounded-xl", "px-2.5", "py-2",
                "text-left", "text-sm", "font-semibold", "text-rose-300", "transition", "hover:bg-rose-500/10",
                "hover:text-rose-200", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-rose-400/50",
                "disabled:cursor-wait", "disabled:opacity-60",
            )
            attr("type", "button")
            attr("role", "menuitem")
            if (loading) disabled()
            onClick {
                if (loading) return@onClick
                loading = true
                closeMenu()
                coroutineScope.launch {
                    try {
                        val success = authenticationController?.logout() == true
                        if (success) window.location.replace(BasePath.prependTo("/"))
                    } finally {
                        loading = false
                    }
                }
            }
        }) {
            Span({
                classes(
                    "grid", "size-7", "shrink-0", "place-items-center", "rounded-lg", "bg-rose-400/10",
                    "ring-1", "ring-inset", "ring-rose-400/15",
                )
            }) {
                LucideLogOut(Modifier.ariaHidden().attrsModifier {
                    classes("size-4")
                })
            }
            Text(if (loading) "Logging out…" else "Log out")
        }
    }
}

@Composable
private fun LoadingState() {
    Div({
        classes(
            "inline-flex", "items-center", "justify-center", "gap-2", "rounded-lg", "border", "border-slate-700/50",
            "bg-slate-900/50", "px-2.5", "py-2", "text-xs", "font-semibold", "text-slate-400", "shadow-sm",
            "shadow-black/20", "lg:px-3",
        )
        attr("role", "status")
        attr("aria-live", "polite")
        attr("aria-label", "Checking session")
    }) {
        LoadingIndicator(LoadingIndicatorSize.Tiny) { classes("border-t-slate-300!") }
        Span({ classes("hidden", "lg:inline") }) { Text("Checking session…") }
    }
}

@Composable
private fun FailedState() {
    val message = "Unable to check your account. Refresh the page to try again."
    Tooltip(message, attrs = { classes("shrink-0") }) {
        Div({
            classes(
                "inline-flex", "items-center", "justify-center", "gap-2", "rounded-lg", "border", "border-rose-500/30",
                "bg-rose-500/10", "px-3", "py-2", "text-xs", "font-semibold", "text-rose-300", "shadow-sm",
                "shadow-black/20", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-rose-400/50",
            )
            role("alert")
            ariaLabel(message)
            tabIndex(0)
        }) {
            LucideTriangleAlert(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0")
            })
            Span({ classes("hidden", "lg:inline") }) { Text("Account unavailable") }
        }
    }
}

@Composable
private fun LogInButton() {
    val discordOAuth2ApiClient = rememberDiscordOAuth2Client()
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(false) }

    Button({
        classes(
            "inline-flex", "shrink-0", "cursor-pointer", "items-center", "justify-center", "gap-2", "rounded-lg", "border",
            "border-[#5865F2]", "bg-[#5865F2]", "px-2.5", "py-2", "text-xs", "font-bold", "text-white", "lg:px-3",
            "shadow-sm", "shadow-indigo-950/30", "transition", "hover:border-[#4752C4]", "hover:bg-[#4752C4]",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-[#5865F2]/70", "whitespace-nowrap",
            "disabled:cursor-wait", "disabled:opacity-70",
        )
        ariaLabel(if (loading) "Connecting to Discord" else "Log in with Discord")
        if (loading) disabled()
        onClick {
            if (loading) return@onClick
            loading = true
            scope.launch {
                try {
                    val url = discordOAuth2ApiClient.createAuthorization(OAuth2Flow.WebLogin)
                    window.location.assign(url)
                } finally {
                    loading = false
                }
            }
        }
    }) {
        DiscordIcon { classes("size-4", "shrink-0") }
        Span({ classes("hidden", "lg:inline") }) { Text(if (loading) "Connecting…" else "Log in") }
    }
}
