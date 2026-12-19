package de.mineking.hexo.web.pages.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.rated
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.loadValue
import de.mineking.hexo.utils.types.page
import de.mineking.hexo.web.components.ActionButton
import de.mineking.hexo.web.components.EmptyStateCard
import de.mineking.hexo.web.components.Pagination
import de.mineking.hexo.web.components.RatedFilter
import de.mineking.hexo.web.components.RatedFilterControl
import de.mineking.hexo.web.components.Toaster
import de.mineking.hexo.web.components.rememberToaster
import de.mineking.hexo.web.components.toListWithToasts
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.map
import de.mineking.hexo.web.rememberEffectiveRepositories
import de.mineking.hexo.web.rememberQueryParameter
import org.jetbrains.compose.web.dom.Div

private const val PAGE_SIZE = 10
private const val MAX_GAMES = 500

@InitRoute
fun initGameHistoryPage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.FinishedGameList))
}

@Page
@Composable
fun GameHistoryPage() {
    val client = rememberEffectiveRepositories()
    var page by rememberQueryParameter("page").map(transform = { it?.toIntOrNull() ?: 1 }, transformBack = { it.toString() })
    var filter by rememberQueryParameter("rated").map(
        transform = { RatedFilter.fromQuery(it) },
        transformBack = { it.queryValue },
    )

    Div({ classes("lg:h-12") })
    GlobalGameHistory(
        client?.finishedGameRepository,
        page,
        filter,
        onPageChange = { page = it },
        onFilterChange = {
            filter = it
            page = 1
        },
    )
}

@Composable
private fun GlobalGameHistory(
    repository: FinishedGameRepository?,
    page: Int,
    filter: RatedFilter,
    onPageChange: (Int) -> Unit,
    onFilterChange: (RatedFilter) -> Unit,
) {
    val toaster = rememberToaster()
    var state by remember { mutableStateOf<EntityState<Pair<List<FinishedGameSnapshot>, Int>, Nothing>>(EntityState.Loading) }
    var previousGames by remember { mutableStateOf(emptyList<FinishedGameSnapshot>()) }
    val history = (state as? EntityState.Data)?.value
    val games = history?.first ?: previousGames
    val totalGameCount = history?.second

    LaunchedEffect(repository, page, filter) {
        previousGames = games
        state = EntityState.Loading
        if (repository != null) {
            state = loadValue { loadGameHistory(repository, page, filter, toaster) }
        }
    }

    GameHistory(
        games = games,
        supportingText = when (totalGameCount) {
            null -> "Review recently completed games"
            1 -> "Review 1 completed game"
            else -> "Review $totalGameCount completed games"
        },
        loading = state == EntityState.Loading,
        failed = state is EntityState.Error || state is EntityState.Failed,
        headerActions = {
            Div({ classes("flex", "w-full", "justify-end", "sm:w-auto") }) {
                RatedFilterControl(filter, enabled = repository != null, onChange = onFilterChange)
            }
        },
        footer = {
            Pagination(
                currentPage = page,
                totalPages = ((totalGameCount ?: 0).coerceAtMost(MAX_GAMES) + PAGE_SIZE - 1) / PAGE_SIZE,
                onPageChange = onPageChange,
                surroundingPageCount = 4,
            )
        },
        emptyContent = { EmptyGameState(filter, page, totalGameCount, onPageChange) },
    )
}

private suspend fun loadGameHistory(
    repository: FinishedGameRepository,
    page: Int,
    filter: RatedFilter,
    toaster: Toaster,
): Pair<List<FinishedGameSnapshot>, Int> {
    val result = repository.getGlobalHistory(Selector.page(page, PAGE_SIZE).rated(filter.rated))
    val games = result.toListWithToasts(
        toaster,
        errorMessage = "Some game history sources failed; results may be incomplete.",
        toastKey = "game-history-errors",
    )
    return games to result.totalCount
}

@Composable
private fun EmptyGameState(filter: RatedFilter, page: Int, totalGameCount: Int?, onPageChange: (Int) -> Unit) {
    val description = if (page == 1 && filter != RatedFilter.All) {
        "No ${filter.label.lowercase()} games have been recorded yet."
    } else {
        "There are no games to show on this page."
    }
    EmptyStateCard(
        title = if (page == 1) "No finished games" else "No more games",
        description = description,
    ) {
        if (page > 1) {
            ActionButton(label = "Previous page", tooltip = "Go to the previous page of games", onClick = {
                val lastPage = ((totalGameCount ?: 0).coerceAtMost(MAX_GAMES) + PAGE_SIZE - 1) / PAGE_SIZE
                onPageChange((page - 1).coerceAtMost(lastPage).coerceAtLeast(1))
            })
        }
    }
}
