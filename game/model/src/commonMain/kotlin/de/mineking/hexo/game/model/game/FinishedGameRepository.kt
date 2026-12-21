package de.mineking.hexo.game.model.game

import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileNotFoundError
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.utils.coroutines.FirstSuccessStrategy
import de.mineking.hexo.utils.coroutines.awaitFirstSuccess
import de.mineking.hexo.utils.coroutines.mergeQueryResults
import de.mineking.hexo.utils.types.EntityRepository
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.SelectorFilter
import de.mineking.hexo.utils.types.adjustFilter
import kotlinx.serialization.Serializable

@Serializable
data class FinishedGameFilter(val rated: Boolean? = null) : SelectorFilter<FinishedGameSnapshot>
typealias FinishedGameSelector = Selector<FinishedGameSnapshot, FinishedGameFilter>

fun FinishedGameSelector.rated(rated: Boolean?) = adjustFilter(::FinishedGameFilter) { it.copy(rated = rated) }

@Serializable
sealed interface GameQueryError : IError

@Serializable
data object GameNotFoundError : GameQueryError

interface FinishedGameRepository : EntityRepository<FinishedGameSnapshot, GameId> {
    suspend fun getGame(id: GameId): Result<FinishedGame, GameQueryError>

    suspend fun getGlobalHistory(selector: FinishedGameSelector = Selector): QueryResult<FinishedGameSnapshot>
    suspend fun getProfileHistory(
        profile: ProfileId,
        selector: FinishedGameSelector = Selector,
    ): Result<QueryResult<FinishedGameSnapshot>, ProfileQueryError>

    companion object Empty : FinishedGameRepository {
        override val url = ""

        override suspend fun getGame(id: GameId) = Result.Error(GameNotFoundError)
        override suspend fun getGlobalHistory(selector: FinishedGameSelector) = QueryResult.Empty
        override suspend fun getProfileHistory(profile: ProfileId, selector: FinishedGameSelector) = Result.Error(ProfileNotFoundError)
    }
}

operator fun FinishedGameRepository.plus(other: FinishedGameRepository) = object : FinishedGameRepository {
    override val url get() = this@plus.url
    override fun urlOf(id: GameId) = this@plus.urlOf(id)

    override suspend fun getGame(id: GameId) = awaitFirstSuccess(
        { this@plus.getGame(id) },
        { other.getGame(id) },
    )

    override suspend fun getGlobalHistory(selector: FinishedGameSelector): QueryResult<FinishedGameSnapshot> {
        require(selector.offset == null || selector.offset == 0) {
            "Merged global history only supports the first page"
        }

        return mergeQueryResults(
            selector,
            first = { this@plus.getGlobalHistory(it) },
            second = { other.getGlobalHistory(it) },
        )
    }

    override suspend fun getProfileHistory(profile: ProfileId, selector: FinishedGameSelector) = awaitFirstSuccess(
        { this@plus.getProfileHistory(profile, selector) },
        { other.getProfileHistory(profile, selector) },
        strategy = FirstSuccessStrategy.INPUT_ORDER,
    )
}
