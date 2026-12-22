package de.mineking.hexo.web.pages.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaLabel
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideClock
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import com.varabyte.kobweb.silk.components.icons.lucide.LucideX
import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.rated
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.loadValue
import de.mineking.hexo.utils.types.page
import de.mineking.hexo.web.board.GameBoardPane
import de.mineking.hexo.web.board.PlayerName
import de.mineking.hexo.web.board.gamePlayer
import de.mineking.hexo.web.board.rememberGameBoardViewManager
import de.mineking.hexo.web.components.Badge
import de.mineking.hexo.web.components.CardLoadingState
import de.mineking.hexo.web.components.DataProviderIndicator
import de.mineking.hexo.web.components.GameTypeBadge
import de.mineking.hexo.web.components.LoadingIndicator
import de.mineking.hexo.web.components.cards.Card
import de.mineking.hexo.web.components.cards.CardHeader
import de.mineking.hexo.web.components.cards.EmptyStateCard
import de.mineking.hexo.web.components.cards.TechnicalErrorState
import de.mineking.hexo.web.components.controls.ActionButton
import de.mineking.hexo.web.components.lists.ListPanel
import de.mineking.hexo.web.components.lists.Pagination
import de.mineking.hexo.web.components.lists.RatedFilter
import de.mineking.hexo.web.components.lists.RatedFilterControl
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.components.rememberToaster
import de.mineking.hexo.web.components.toListWithToasts
import de.mineking.hexo.web.formatCompact
import de.mineking.hexo.web.layout.AppRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.H2
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.js.Date
import kotlin.time.Duration.Companion.milliseconds

private const val PAGE_SIZE = 10
private const val MAX_GAMES = 500

private data class GameHistoryPageData(val games: List<FinishedGameSnapshot>, val totalCount: Int)
private data class GameHistoryRequest(val page: Int, val filter: RatedFilter)

/** Each tab retains its current result while inactive; changing pages loads a fresh result. */
@Composable
fun PaginatedGameHistory(
    sourceKey: Any?,
    page: Int,
    filter: RatedFilter,
    onPageChange: (Int) -> Unit,
    onFilterChange: (RatedFilter) -> Unit,
    loadHistory: suspend (FinishedGameSelector) -> QueryResult<FinishedGameSnapshot>,
    title: String = "Match history",
    supportingText: String = "Review recently completed games",
    enabled: Boolean = true,
    sourceTabs: (@Composable () -> Unit)? = null,
) {
    val state = rememberGameHistoryPageState(sourceKey, page, filter, enabled, loadHistory)
    val history = (state as? EntityState.Data)?.value
    val totalGameCount = history?.totalCount
    val totalPages = ((totalGameCount ?: 0).coerceAtMost(MAX_GAMES) + PAGE_SIZE - 1) / PAGE_SIZE

    GameHistory(
        games = history?.games.orEmpty(),
        title = title,
        supportingText = historySupportingText(totalGameCount, supportingText),
        loading = state == EntityState.Loading,
        failed = state is EntityState.Error || state is EntityState.Failed,
        headerActions = {
            GameHistoryFilterControl(filter, enabled, onFilterChange, onPageChange)
        },
        sourceTabs = sourceTabs,
        footer = {
            Pagination(
                currentPage = page,
                totalPages = totalPages,
                onPageChange = onPageChange,
                surroundingPageCount = 4,
            )
        },
        emptyContent = {
            GameHistoryEmptyState(page, filter, totalPages, onPageChange)
        },
    )
}

@Composable
private fun rememberGameHistoryPageState(
    sourceKey: Any?,
    page: Int,
    filter: RatedFilter,
    enabled: Boolean,
    loadHistory: suspend (FinishedGameSelector) -> QueryResult<FinishedGameSnapshot>,
): EntityState<GameHistoryPageData, Nothing> {
    val toaster = rememberToaster()
    val currentLoader by rememberUpdatedState(loadHistory)
    var state by remember(sourceKey) {
        mutableStateOf<EntityState<GameHistoryPageData, Nothing>>(EntityState.Loading)
    }
    var stateRequest by remember(sourceKey) { mutableStateOf<GameHistoryRequest?>(null) }
    val request = GameHistoryRequest(page, filter)

    LaunchedEffect(sourceKey, request, enabled) {
        if (!enabled || (stateRequest == request && state is EntityState.Data)) return@LaunchedEffect
        stateRequest = request
        state = EntityState.Loading
        state = loadValue {
            val result = currentLoader(Selector.page(page, PAGE_SIZE).rated(filter.rated))
            val games = result.toListWithToasts(
                toaster,
                errorMessage = "Some game history sources failed; results may be incomplete.",
                toastKey = "game-history-errors",
            )
            GameHistoryPageData(games, result.totalCount)
        }
    }

    return if (stateRequest == request) state else EntityState.Loading
}

private fun historySupportingText(totalGameCount: Int?, defaultText: String): String = when (totalGameCount) {
    null -> defaultText
    1 -> "Review 1 completed game"
    else -> "Review $totalGameCount completed games"
}

@Composable
private fun GameHistoryFilterControl(
    filter: RatedFilter,
    enabled: Boolean,
    onFilterChange: (RatedFilter) -> Unit,
    onPageChange: (Int) -> Unit,
) {
    Div({ classes("flex", "w-full", "justify-end", "sm:w-auto") }) {
        RatedFilterControl(filter, enabled = enabled, onChange = {
            onFilterChange(it)
            onPageChange(1)
        })
    }
}

@Composable
private fun GameHistoryEmptyState(
    page: Int,
    filter: RatedFilter,
    totalPages: Int,
    onPageChange: (Int) -> Unit,
) {
    EmptyStateCard(
        title = if (page == 1) "No finished games" else "No more games",
        description = if (page == 1 && filter != RatedFilter.All) {
            "No ${filter.label.lowercase()} games have been recorded yet."
        } else {
            "There are no games to show on this page."
        },
    ) {
        if (page > 1) {
            ActionButton(label = "Previous page", tooltip = "Go to the previous page of games", onClick = {
                onPageChange((page - 1).coerceAtMost(totalPages).coerceAtLeast(1))
            })
        }
    }
}

private class GamePreviewState {
    var selection by mutableStateOf<FinishedGameSnapshot?>(null)
        private set
    private var revision = 0
    var game by mutableStateOf<EntityState<FinishedGame, Nothing>>(EntityState.Loading)
        private set
    var closing by mutableStateOf(false)
        private set

    fun open(selectedGame: FinishedGameSnapshot) {
        revision++
        selection = selectedGame
        game = EntityState.Loading
        closing = false
    }

    suspend fun loadSelection() {
        val selectedGame = selection ?: return
        val requestRevision = revision
        val result = loadValue { selectedGame.withPosition() }
        if (revision == requestRevision && selection?.id == selectedGame.id) {
            game = result
        }
    }

    suspend fun close() {
        val closeRevision = ++revision
        closing = true
        delay(180.milliseconds)
        if (revision == closeRevision) reset()
    }

    fun reset() {
        revision++
        selection = null
        game = EntityState.Loading
        closing = false
    }
}

/** Renders finished games independently of their source, with an optional filter and pagination. */
@Composable
fun GameHistory(
    games: List<FinishedGameSnapshot>,
    title: String = "Match history",
    supportingText: String? = null,
    loading: Boolean = false,
    failed: Boolean = false,
    headerActions: (@Composable () -> Unit)? = null,
    sourceTabs: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    emptyContent: @Composable () -> Unit = {
        EmptyStateCard("No finished games", "There are no games to show.")
    },
) {
    val preview = remember { GamePreviewState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(games, loading) {
        preview.reset()
    }
    LaunchedEffect(preview.selection, preview.closing) {
        if (!preview.closing) preview.loadSelection()
    }

    GameHistoryLayout(games, preview) {
        Card({
            classes("flex", "min-h-0", "w-full", "flex-col", "gap-4", "overflow-hidden", "p-4")
            if (games.isNotEmpty()) classes("flex-1") else classes("shrink-0")
        }) {
            Div({ classes("flex", "shrink-0", "flex-wrap", "items-center", "justify-between", "gap-3") }) {
                CardHeader(
                    title = title,
                    supportingText = supportingText,
                    iconAttrs = { classes("border-sky-400/25", "bg-sky-400/10", "text-sky-300") },
                ) {
                    LucideClock(Modifier.ariaHidden().attrsModifier {
                        classes("size-4", "fill-none", "stroke-current")
                    })
                }
                headerActions?.invoke()
            }
            sourceTabs?.invoke()
            when {
                failed -> TechnicalErrorState()
                loading && games.isEmpty() -> CardLoadingState("Loading finished games")
                games.isEmpty() -> emptyContent()
                else -> Div({ classes("relative", "flex", "min-h-0", "flex-1", "flex-col", "gap-4") }) {
                    GameRows(games, preview.selection) { game ->
                        scope.launch { preview.toggle(game) }
                    }
                    footer?.invoke()
                    if (loading) {
                        Div({
                            classes(
                                "absolute", "inset-0", "z-10", "grid", "place-items-center", "rounded-xl",
                                "bg-slate-900/70", "backdrop-blur-[2px]",
                            )
                            ariaLabel("Loading games")
                        }) {
                            LoadingIndicator()
                        }
                    }
                }
            }
        }
    }
}

private suspend fun GamePreviewState.toggle(game: FinishedGameSnapshot) {
    if (selection?.id == game.id) close() else open(game)
}

@Composable
private fun GameHistoryLayout(
    games: List<FinishedGameSnapshot>,
    preview: GamePreviewState,
    content: @Composable () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    Div({
        classes("mx-auto", "flex", "min-h-0", "w-full", "gap-4")
        if (games.isNotEmpty() || preview.selection != null) classes("flex-1")
        if (preview.selection == null) {
            classes("max-w-5xl")
        } else {
            classes("max-w-none", "flex-col", "lg:grid", "lg:grid-cols-[minmax(26rem,1fr)_minmax(0,2fr)]")
        }
    }) {
        content()

        preview.selection?.let { selectedGame ->
            GamePreview(selectedGame, preview.game, closing = preview.closing) {
                coroutineScope.launch { preview.close() }
            }
        }
    }
}

@Composable
private fun GameRows(
    games: List<FinishedGameSnapshot>,
    previewGame: FinishedGameSnapshot?,
    onPreview: (FinishedGameSnapshot) -> Unit,
) {
    ListPanel(
        items = games,
        itemKey = { it.id },
        attrs = { classes("flex-1", "pr-2") },
    ) { game ->
        GameRow(game, previewing = game.id == previewGame?.id, onPreview = { onPreview(game) })
    }
}

@Composable
private fun GameRow(game: FinishedGameSnapshot, previewing: Boolean, onPreview: () -> Unit) {
    Div({
        classes(
            "relative", "grid", "gap-4", "p-4", "md:grid-cols-[minmax(0,1fr)_auto]", "md:items-center",
        )
        if (previewing) {
            classes(
                "bg-slate-800/70", "shadow-[inset_0_1px_0_rgb(255_255_255/0.04)]", "hover:bg-slate-800/80",
            )
            ariaLabel("Currently previewing this game")
        }
    }) {
        if (previewing) {
            GameRowPreviewIndicator()
        }
        Div({ classes("min-w-0") }) {
            Div({ classes("flex", "flex-wrap", "items-center", "gap-2") }) {
                game.players.forEachIndexed { index, player ->
                    if (index > 0) {
                        Span({ classes("text-xs", "font-medium", "text-slate-500") }) {
                            Text("vs")
                        }
                    }
                    PlayerName(player.gamePlayer) {
                        classes("font-semibold")
                        if (player == game.result.winner) classes("font-bold", "text-emerald-200!")
                    }
                }
            }
            P({ classes("mt-1", "mb-4", "block", "text-xs", "text-slate-500") }) {
                Text(Date(game.startedAt.toEpochMilliseconds().toDouble()).formatMinutePrecision())
            }
            Div({ classes("mt-2", "flex", "flex-wrap", "items-center", "gap-2") }) {
                GameTypeBadge(game.options, game.tournament)
                Badge {
                    Text(game.result.duration.formatCompact())
                }
                Badge {
                    Text("${game.moveCount} moves")
                }
            }
        }

        Div({ classes("flex", "w-full", "min-w-0", "items-center", "justify-between", "gap-3", "md:w-auto", "md:justify-end") }) {
            game.provider?.let { DataProviderIndicator(it) }
            GameRowActions(game, previewing, onPreview)
        }
    }
}

@Composable
private fun GameRowPreviewIndicator() {
    Span({
        classes(
            "absolute", "inset-y-0", "left-0", "w-1", "bg-linear-to-b", "from-sky-300", "to-sky-500",
            "shadow-sm", "shadow-sky-500/30",
        )
        attr("aria-hidden", "true")
    })
}

@Composable
private fun GameRowActions(game: FinishedGameSnapshot, previewing: Boolean, onPreview: () -> Unit) {
    Div({ classes("flex", "min-w-0", "flex-1", "flex-col", "items-stretch", "justify-end", "gap-2", "md:w-auto", "md:flex-none") }) {
        Anchor(AppRoute.FinishedGame(game.id), {
            classes(
                "group", "inline-flex", "shrink-0", "items-center", "justify-center", "gap-2", "rounded-lg",
                "border", "border-slate-700", "bg-slate-800/70", "px-4", "py-2", "text-sm", "font-semibold",
                "text-slate-300", "transition", "hover:border-slate-600", "hover:bg-slate-700/70",
                "hover:text-slate-100", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/60",
            )
        }) {
            Text("Review game")
            LucideChevronRight(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0", "transition-transform", "group-hover:translate-x-0.5")
            })
        }
        Button({
            classes(
                "group", "hidden", "w-full", "cursor-pointer", "items-center", "justify-center", "gap-2",
                "md:inline-flex",
                "rounded-lg", "border", "px-4", "py-2", "text-sm", "font-semibold", "transition",
                "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-sky-400/50",
            )
            if (previewing) {
                classes("border-sky-400/40", "bg-sky-500/15", "text-sky-200", "hover:bg-sky-500/20")
            } else {
                classes(
                    "border-slate-700", "bg-slate-950/60", "text-slate-400", "hover:border-slate-600",
                    "hover:bg-slate-800/70", "hover:text-slate-100",
                )
            }
            onClick { onPreview() }
        }) {
            Text(if (previewing) "Hide preview" else "Preview")
            LucideEye(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "shrink-0")
            })
        }
    }
}

@Composable
private fun GamePreview(
    game: FinishedGameSnapshot,
    positionedGame: EntityState<FinishedGame, Nothing>,
    closing: Boolean,
    onClose: () -> Unit,
) {
    Div({
        classes("hidden", "min-h-0", "min-w-0", "game-preview-enter", "md:flex")
        if (closing) classes("game-preview-exit")
    }) {
        if (positionedGame !is EntityState.Data) {
            Div({
                classes(
                    "relative", "grid", "min-h-96", "min-w-0", "flex-1", "place-items-center", "rounded-2xl",
                    "border", "border-slate-800", "bg-slate-900", "shadow-2xl",
                )
                ariaLabel(if (positionedGame == EntityState.Loading) "Loading game preview" else "Could not load game preview")
            }) {
                when (positionedGame) {
                    EntityState.Loading -> LoadingIndicator()
                    is EntityState.Error, is EntityState.Failed -> TechnicalErrorState()
                    is EntityState.Data -> Unit
                }
                GamePreviewHeader(game, onClose)
            }
        } else {
            val boardViewManager = rememberGameBoardViewManager(watchParty = null)
            GameBoardPane(game = positionedGame.value, isLive = false, plain = true, boardViewManager = boardViewManager) {
                GamePreviewHeader(game, onClose)
            }
        }
    }
}

@Composable
private fun GamePreviewHeader(game: FinishedGameSnapshot, onClose: () -> Unit) {
    Div({
        classes(
            "absolute", "left-3", "top-3", "z-20", "min-w-0", "max-w-[calc(100%-4.5rem)]",
            "rounded-lg", "border", "border-slate-700/80", "bg-slate-950/85", "px-3", "py-2",
            "shadow-lg", "shadow-black/25", "backdrop-blur-sm",
        )
    }) {
        Div({ classes("mb-0.5", "flex", "items-center", "gap-1.5") }) {
            LucideEye(Modifier.ariaHidden().attrsModifier {
                classes("size-3", "text-sky-300")
            })
            Span({ classes("text-[0.65rem]", "font-bold", "tracking-widest", "text-sky-300", "uppercase") }) {
                Text("Previewing")
            }
        }
        H2({ classes("flex", "min-w-0", "items-center", "gap-1", "truncate", "text-sm", "font-semibold", "text-slate-100") }) {
            game.players.forEachIndexed { index, player ->
                if (index > 0) Text(" vs ")
                val profileId = player.profile.reference?.id
                if (profileId != null) {
                    Anchor(AppRoute.Profile(profileId), { classes("truncate", "hover:underline") }) {
                        Text(player.profile.displayName)
                    }
                } else {
                    Text(player.profile.displayName)
                }
            }
        }
    }

    Button({
        ariaLabel("Hide preview")
        classes(
            "grid", "size-8", "shrink-0", "cursor-pointer", "place-items-center", "rounded-md",
            "text-slate-400", "transition", "hover:bg-slate-800", "hover:text-rose-400",
            "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-rose-400/50",
            "absolute", "top-2", "right-2",
        )
        onClick { onClose() }
    }) {
        LucideX(Modifier.ariaHidden())
    }
}

private fun Date.formatMinutePrecision(): String {
    val hours = getHours().toString().padStart(2, '0')
    val minutes = getMinutes().toString().padStart(2, '0')
    return "${toLocaleDateString()}, $hours:$minutes"
}
