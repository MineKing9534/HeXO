package de.mineking.hexo.web.pages.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaLabel
import com.varabyte.kobweb.compose.css.role
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.PageContext
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.silk.components.icons.lucide.LucideSearch
import com.varabyte.kobweb.silk.components.icons.lucide.LucideUsers
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.loadValue
import de.mineking.hexo.web.components.controls.TextInput
import de.mineking.hexo.web.components.navigation.PageHero
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberQueryParameter
import kotlinx.browser.document
import kotlinx.coroutines.delay
import org.jetbrains.compose.web.attributes.AutoComplete
import org.jetbrains.compose.web.attributes.autoComplete
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Text
import kotlin.time.Duration.Companion.milliseconds

private const val MAX_SUGGESTIONS = 5

@InitRoute
fun initProfilesPage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.Profiles))
}

@Page
@Composable
fun ProfilesPage(ctx: PageContext) {
    val repositories = rememberEffectiveRepositories()
    val nameParameter = rememberQueryParameter("name")
    var name by remember { mutableStateOf(nameParameter.value.orEmpty()) }
    val query = name.trim()
    var searchQuery by remember { mutableStateOf(query) }
    var search by remember(repositories, searchQuery) { mutableStateOf<EntityState<List<Profile>, Nothing>>(EntityState.Loading) }
    var activeIndex by remember(query) { mutableStateOf(-1) }
    var dismissed by remember(query) { mutableStateOf(false) }
    val suggestions = (search as? EntityState.Data)?.value.orEmpty()
    val expanded = query.length >= 2 && query == searchQuery && !dismissed && suggestions.isNotEmpty()
    val feedbackState: EntityState<List<Profile>, Nothing> =
        if (query.length >= 2 && query != searchQuery) EntityState.Loading else search

    ProfileSearchUrlEffects(
        name = name,
        urlName = nameParameter.value,
        onNameFromUrl = { name = it },
        onUrlNameChange = { nameParameter.value = it },
    )
    ProfileSearchQueryEffect(query) { searchQuery = it }
    LaunchedEffect(repositories, searchQuery) {
        if (searchQuery.length < 2 || repositories == null) return@LaunchedEffect
        search = loadValue {
            repositories.profileRepository.getProfilesByName(searchQuery).distinctBy { it.id }.take(MAX_SUGGESTIONS)
        }
    }

    ProfileSearchScrollEffect(activeIndex, expanded, suggestions)
    ProfileSearchContent(
        name = name,
        query = query,
        dismissed = dismissed,
        expanded = expanded,
        suggestions = suggestions,
        activeIndex = activeIndex,
        feedbackState = feedbackState,
        onNameChange = { name = it },
        onActiveIndexChange = { activeIndex = it },
        onDismissedChange = { dismissed = it },
        onProfileSelected = { profile -> ctx.router.navigateTo(AppRoute.Profile(profile.id).href) },
    )
}

@Composable
private fun ProfileSearchUrlEffects(
    name: String,
    urlName: String?,
    onNameFromUrl: (String) -> Unit,
    onUrlNameChange: (String?) -> Unit,
) {
    LaunchedEffect(urlName) {
        val currentUrlName = urlName.orEmpty()
        if (currentUrlName != name) onNameFromUrl(currentUrlName)
    }
    LaunchedEffect(name) {
        delay(300.milliseconds)
        val nextUrlName = name.ifBlank { null }
        if (urlName != nextUrlName) onUrlNameChange(nextUrlName)
    }
}

@Composable
private fun ProfileSearchQueryEffect(query: String, onQueryDebounced: (String) -> Unit) {
    LaunchedEffect(query) {
        if (query.length >= 2) delay(150.milliseconds)
        onQueryDebounced(query)
    }
}

@Composable
private fun ProfileSearchScrollEffect(activeIndex: Int, expanded: Boolean, suggestions: List<Profile>) {
    LaunchedEffect(activeIndex, expanded) {
        if (!expanded || activeIndex !in suggestions.indices) return@LaunchedEffect
        val list = document.getElementById("profile-suggestions") ?: return@LaunchedEffect
        val option = document.getElementById("profile-suggestion-$activeIndex") ?: return@LaunchedEffect
        val listBounds = list.getBoundingClientRect()
        val optionBounds = option.getBoundingClientRect()
        when {
            optionBounds.top < listBounds.top -> list.scrollTop += optionBounds.top - listBounds.top
            optionBounds.bottom > listBounds.bottom -> list.scrollTop += optionBounds.bottom - listBounds.bottom
        }
    }
}

@Composable
private fun ProfileSearchContent(
    name: String,
    query: String,
    dismissed: Boolean,
    expanded: Boolean,
    suggestions: List<Profile>,
    activeIndex: Int,
    feedbackState: EntityState<List<Profile>, Nothing>,
    onNameChange: (String) -> Unit,
    onActiveIndexChange: (Int) -> Unit,
    onDismissedChange: (Boolean) -> Unit,
    onProfileSelected: (Profile) -> Unit,
) {
    Div({ classes("min-h-0", "flex-1", "overflow-y-auto", "px-4", "pb-12") }) {
        Div({ classes("mx-auto", "w-full", "max-w-3xl", "pt-12", "sm:pt-20") }) {
            PageHero(
                eyebrow = "Player directory",
                title = "Find a player",
                description = "Search the community for player profiles, statistics, and match history.",
            ) {
                LucideUsers(Modifier.ariaHidden().attrsModifier { classes("size-8") })
            }
            ProfileSearchInput(
                ProfileSearchInputState(
                    name = name,
                    expanded = expanded,
                    suggestions = suggestions,
                    activeIndex = activeIndex,
                    onNameChange = onNameChange,
                    onActiveIndexChange = onActiveIndexChange,
                    onDismissedChange = onDismissedChange,
                    onProfileSelected = onProfileSelected,
                ),
            )
            Div({ classes("mx-auto", "mt-4", "min-h-8", "w-full", "max-w-2xl") }) {
                ProfileSearchFeedback(query, dismissed, feedbackState)
            }
            ProfileSearchResults(suggestions, activeIndex, expanded)
        }
    }
}

private data class ProfileSearchInputState(
    val name: String,
    val expanded: Boolean,
    val suggestions: List<Profile>,
    val activeIndex: Int,
    val onNameChange: (String) -> Unit,
    val onActiveIndexChange: (Int) -> Unit,
    val onDismissedChange: (Boolean) -> Unit,
    val onProfileSelected: (Profile) -> Unit,
)

@Composable
private fun ProfileSearchInput(input: ProfileSearchInputState) {
    Div({ classes("relative", "mx-auto", "mt-9", "w-full", "max-w-2xl") }) {
        LucideSearch(
            Modifier.ariaHidden().attrsModifier {
                classes("pointer-events-none", "absolute", "left-4", "top-1/2", "-translate-y-1/2", "size-5", "text-slate-500")
            },
        )
        ProfileSearchTextInput(input)
    }
}

@Composable
private fun ProfileSearchTextInput(input: ProfileSearchInputState) {
    TextInput(
        input.name,
        onValueChange = {
            input.onNameChange(it)
            input.onActiveIndexChange(-1)
            input.onDismissedChange(false)
        },
        placeholder = "Search by player name",
        attrs = {
            ariaLabel("Search players by name")
            classes(
                "w-full", "rounded-xl", "border-slate-700", "bg-slate-900/70", "py-2.5", "pl-12", "pr-4",
                "text-base", "focus:border-sky-400", "sm:text-lg",
            )
            role("combobox")
            autoComplete(AutoComplete.off)
            attr("aria-autocomplete", "list")
            attr("aria-controls", "profile-suggestions")
            attr("aria-expanded", input.expanded.toString())
            if (input.expanded && input.activeIndex in input.suggestions.indices) {
                attr("aria-activedescendant", "profile-suggestion-${input.activeIndex}")
            }
            onFocus { input.onDismissedChange(false) }
            onKeyDown { event ->
                if (event.nativeEvent.asDynamic().isComposing == true) return@onKeyDown
                when (event.key) {
                    "ArrowDown", "ArrowUp" -> if (input.suggestions.isNotEmpty()) {
                        event.preventDefault()
                        input.onDismissedChange(false)
                        val nextIndex = if (event.key == "ArrowDown") {
                            (input.activeIndex + 1).mod(input.suggestions.size)
                        } else if (input.activeIndex <= 0) {
                            input.suggestions.lastIndex
                        } else {
                            input.activeIndex - 1
                        }
                        input.onActiveIndexChange(nextIndex)
                    }
                    "Enter" -> if (input.expanded) {
                        event.preventDefault()
                        input.onProfileSelected(input.suggestions[input.activeIndex.coerceIn(input.suggestions.indices)])
                    }
                    "Escape" -> {
                        input.onDismissedChange(true)
                        input.onActiveIndexChange(-1)
                    }
                }
            }
        },
    )
}

@Composable
private fun ProfileSearchResults(suggestions: List<Profile>, activeIndex: Int, expanded: Boolean) {
    if (!expanded) return
    Div({ classes("mx-auto", "mt-8", "max-w-2xl") }) {
        Div({ classes("mb-3", "flex", "items-center", "justify-between", "px-1") }) {
            P({ classes("text-xs", "font-semibold", "uppercase", "tracking-[0.18em]", "text-slate-400") }) {
                Text("Search results")
            }
            P({ classes("text-xs", "text-slate-500") }) { Text("${suggestions.size} players found") }
        }
        Div({
            id("profile-suggestions")
            role("listbox")
            ariaLabel("Player suggestions")
            classes("max-h-72", "overflow-y-auto", "overflow-hidden", "rounded-xl", "border", "border-slate-800", "bg-slate-900/60")
        }) {
            suggestions.forEachIndexed { index, profile ->
                key(profile.id) {
                    ProfilePreview(profile, index, activeIndex == index)
                }
            }
        }
    }
}

@Composable
private fun ProfileSearchFeedback(
    query: String,
    dismissed: Boolean,
    state: EntityState<List<Profile>, Nothing>,
) {
    when {
        query.length < 2 -> P({ classes("text-center", "text-sm", "text-slate-500") }) {
            Text("Enter at least two characters")
        }
        dismissed -> Unit
        state is EntityState.Loading -> P({
            classes("text-center", "text-sm", "text-slate-400")
            role("status")
        }) {
            Text("Searching players…")
        }
        state is EntityState.Failed || state is EntityState.Error -> P({
            classes("text-center", "text-sm", "text-rose-300")
            role("alert")
        }) {
            Text("Could not search players. Please try again.")
        }
        state is EntityState.Data && state.value.isEmpty() -> P({
            classes("text-center", "text-sm", "text-slate-400")
            role("status")
        }) {
            Text("No players found. Try another name.")
        }
        state is EntityState.Data -> Unit
    }
}
