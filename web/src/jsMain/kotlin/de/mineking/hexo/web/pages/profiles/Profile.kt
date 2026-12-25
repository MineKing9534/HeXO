package de.mineking.hexo.web.pages.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.core.AppGlobals
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.PageContext
import com.varabyte.kobweb.core.RouteInfo
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import com.varabyte.kobweb.core.isExporting
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileIdentifier
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.loadResult
import de.mineking.hexo.utils.types.loadValue
import de.mineking.hexo.utils.types.orNull
import de.mineking.hexo.utils.types.orThrow
import de.mineking.hexo.web.components.CardLoadingState
import de.mineking.hexo.web.components.DataProviderIcon
import de.mineking.hexo.web.components.cards.Card
import de.mineking.hexo.web.components.cards.EmptyStateCard
import de.mineking.hexo.web.components.cards.TechnicalErrorState
import de.mineking.hexo.web.components.lists.RatedFilter
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.pages.games.PaginatedGameHistory
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberHdsRepositories
import de.mineking.hexo.web.rememberHmdRepositories
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H1
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.math.roundToInt

private val RouteInfo.profileId get() = ProfileId(params["id"]!!)

@InitRoute
fun initProfilePage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.Profile(ctx.route.profileId)))
}

@Page("{id}")
@Composable
fun ProfilePage(ctx: PageContext) {
    val repositories = rememberEffectiveRepositories()
    val hmdProfileRepository = rememberHmdRepositories()?.profileRepository
    val hdsProfileRepository = rememberHdsRepositories()?.profileRepository
    val id = ctx.route.profileId
    var profile by remember(repositories, id) { mutableStateOf<EntityState<ProfileWithStatistics, ProfileQueryError>>(EntityState.Loading) }

    LaunchedEffect(repositories, id) {
        if (!AppGlobals.isExporting && repositories != null) {
            profile = loadResult { repositories.profileRepository.getProfile(id) }
        }
    }

    Div({ classes("flex", "min-h-0", "flex-1", "flex-col", "gap-4", "overflow-y-auto", "pb-4") }) {
        Div({ classes("lg:h-8", "shrink-0") })
        when (val state = profile) {
            EntityState.Loading -> ProfileStateCard { CardLoadingState("Loading profile") }
            is EntityState.Error -> ProfileStateCard {
                EmptyStateCard("Profile not found", "This profile is no longer available. Search for another player.")
            }
            is EntityState.Failed -> ProfileStateCard { TechnicalErrorState() }
            is EntityState.Data -> key(state.value.id) {
                val otherProviderRepository = when (state.value.provider) {
                    DataProvider.HMD -> hdsProfileRepository
                    DataProvider.HDS -> hmdProfileRepository
                    else -> null
                }
                ProfileOverview(state.value, otherProviderRepository)
                Div({ classes("flex", "min-h-[32rem]", "flex-1", "flex-col") }) {
                    repositories?.let { ProfileGameHistory(it.finishedGameRepository, state.value.id) }
                }
            }
        }
    }
}

@Composable
private fun ProfileStateCard(content: @Composable () -> Unit) {
    Card({ classes("mx-auto", "w-full", "max-w-5xl", "p-4") }) { content() }
}

@Composable
private fun ProfileOverview(profile: ProfileWithStatistics, otherProviderRepository: ProfileRepository?) {
    val games = profile.statistics.totalGames
    Card({ classes("mx-auto", "w-full", "max-w-5xl", "shrink-0", "p-4", "sm:p-6") }) {
        Div({ classes("flex", "flex-col", "gap-6", "md:flex-row", "md:items-center", "md:justify-between") }) {
            Div({ classes("flex", "min-w-0", "flex-1", "items-center", "gap-4") }) {
                ProfileAvatar(profile, large = true)
                Div({ classes("min-w-0") }) {
                    P({ classes("mb-1", "text-xs", "font-medium", "uppercase", "tracking-widest", "text-slate-500") }) {
                        Text("Player profile")
                    }
                    Div({ classes("flex", "flex-wrap", "items-center", "gap-x-5", "gap-y-1") }) {
                        H1({ classes("break-words", "text-2xl", "font-bold", "leading-tight", "text-slate-100") }) {
                            Text(profile.displayName)
                        }
                        OtherProviderProfileLink(profile, otherProviderRepository)
                    }
                    P({ classes("mt-2", "text-xs", "text-slate-400") }) {
                        Text("Member since ${profile.registeredAt.toString().substringBefore('T')}")
                    }
                }
            }
            Div({
                classes(
                    "grid", "w-full", "shrink-0", "grid-cols-2", "gap-3", "border-t", "border-slate-700/60", "pt-5",
                    "md:grid-cols-3", "md:w-80", "md:border-t-0", "md:border-l", "md:pt-0", "md:pl-6",
                )
            }) {
                Statistic("Games played", games.total.toString())
                Statistic("Wins", games.won.toString())
                Statistic("Win rate", if (games.total == 0) "—" else "${(games.winRate * 100).roundToInt()}%")
                Div({
                    classes("col-span-2", "grid", "gap-2", "border-t", "border-slate-700/60", "pt-3", "md:col-span-3")
                }) {
                    ProfileWinStreakStatistic(
                        "Overall win streak",
                        games.currentWinStreak,
                        games.longestWinStreak,
                    )
                }
            }
        }
    }
}

@Composable
private fun OtherProviderProfileLink(profile: Profile, repository: ProfileRepository?) {
    if (repository == null) return

    var matchingProfile by remember(profile.id, repository) {
        mutableStateOf<EntityState<Profile?, Nothing>>(EntityState.Loading)
    }
    LaunchedEffect(profile.id, profile.displayName, repository) {
        matchingProfile = loadValue {
            repository.getProfile(ProfileIdentifier.Name(profile.displayName))
                .orNull()
        }
    }

    val otherProfile = (matchingProfile as? EntityState.Data)?.value ?: return
    val provider = otherProfile.provider ?: return
    Anchor(AppRoute.Profile(otherProfile.id), {
        classes(
            "inline-flex", "items-center", "gap-1.5", "text-sm", "font-medium", "text-slate-400", "transition-colors",
            "hover:text-slate-100", "focus-visible:outline-none", "focus-visible:underline",
        )
    }) {
        DataProviderIcon(provider, "size-4")
        Span { Text("View ${provider.label} profile →") }
    }
}

@Composable
private fun ProfileWinStreakStatistic(label: String, current: Int, longest: Int) {
    Div({ classes("flex", "items-center", "justify-between", "gap-3") }) {
        P({ classes("text-xs", "text-slate-400") }) { Text(label) }
        P({ classes("text-sm", "font-medium", "tabular-nums", "text-slate-100") }) {
            Text("$current current")
            if (longest > current) {
                Span({ classes("mx-2", "text-slate-500") }) { Text("·") }
                Text("$longest longest")
            }
        }
    }
}

@Composable
private fun Statistic(label: String, value: String) {
    Div({ classes("flex", "min-w-0", "flex-col", "gap-1") }) {
        P({ classes("text-xs", "text-slate-400") }) { Text(label) }
        P({ classes("text-2xl", "font-semibold", "tabular-nums", "text-slate-100") }) { Text(value) }
    }
}

@Composable
private fun ProfileGameHistory(repository: FinishedGameRepository, profileId: ProfileId) {
    var page by remember(profileId) { mutableStateOf(1) }
    var filter by remember(profileId) { mutableStateOf(RatedFilter.All) }

    PaginatedGameHistory(
        sourceKey = repository to profileId,
        page = page,
        filter = filter,
        onPageChange = { page = it },
        onFilterChange = { filter = it },
        title = "Profile history",
        supportingText = "Review this player's completed games",
        loadHistory = { selector ->
            repository.getProfileHistory(profileId, selector)
                .orThrow { IllegalStateException("Profile history unavailable") }
        },
    )
}
