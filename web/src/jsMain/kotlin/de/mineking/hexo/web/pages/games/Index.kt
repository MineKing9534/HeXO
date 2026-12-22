package de.mineking.hexo.web.pages.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.core.Page
import com.varabyte.kobweb.core.data.add
import com.varabyte.kobweb.core.init.InitRoute
import com.varabyte.kobweb.core.init.InitRouteContext
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.web.components.DataProviderIcon
import de.mineking.hexo.web.components.lists.RatedFilter
import de.mineking.hexo.web.components.tabs.CachedTab
import de.mineking.hexo.web.components.tabs.CachedTabs
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.layout.PageData
import de.mineking.hexo.web.map
import de.mineking.hexo.web.rememberHdsRepositories
import de.mineking.hexo.web.rememberHmdRepositories
import de.mineking.hexo.web.rememberQueryParameter
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Text

@InitRoute
fun initGameHistoryPage(ctx: InitRouteContext) {
    ctx.data.add(PageData(AppRoute.FinishedGameList))
}

@Page
@Composable
fun GameHistoryPage() {
    val hmdRepository = rememberHmdRepositories()?.finishedGameRepository
    val hdsRepository = rememberHdsRepositories()?.finishedGameRepository
    var source by rememberQueryParameter("source").map(
        transform = { if (it == DataProvider.HDS.id) DataProvider.HDS else DataProvider.HMD },
        transformBack = { it.id },
    )
    var page by rememberQueryParameter("page").map(transform = { it?.toIntOrNull() ?: 1 }, transformBack = { it.toString() })
    var filter by rememberQueryParameter("rated").map(
        transform = { RatedFilter.fromQuery(it) },
        transformBack = { it.queryValue },
    )

    Div({ classes("lg:h-12") })
    CachedTabs(
        tabs = listOf(
            CachedTab(DataProvider.HMD) {
                DataProviderIcon(DataProvider.HMD)
                Text(DataProvider.HMD.label)
            },
            CachedTab(DataProvider.HDS) {
                DataProviderIcon(DataProvider.HDS)
                Text(DataProvider.HDS.label)
            },
        ),
        selected = source,
        ariaLabel = "Game history source",
        onSelect = { selectedSource ->
            if (selectedSource != source) {
                source = selectedSource
                page = 1
            }
        },
    ) { tab, isSelected, tabBar ->
        val repository = if (tab == DataProvider.HMD) hmdRepository else hdsRepository
        PaginatedGameHistory(
            sourceKey = tab.id to repository,
            page = page,
            filter = filter,
            onPageChange = { page = it },
            onFilterChange = { filter = it },
            enabled = isSelected && repository != null,
            sourceTabs = tabBar,
            loadHistory = { selector -> requireNotNull(repository).getGlobalHistory(selector) },
        )
    }
}
