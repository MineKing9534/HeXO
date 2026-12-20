package de.mineking.hexo.game.model.caching

import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameQueryError
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.utils.cache.CacheConfiguration
import de.mineking.hexo.utils.cache.InMemoryCache
import de.mineking.hexo.utils.types.Result

fun FinishedGameRepository.caching(
    config: CacheConfiguration<GameId, Result<FinishedGame, GameQueryError>>,
): FinishedGameRepository {
    require(this !is CachingFinishedGameRepository)
    return CachingFinishedGameRepository(this, config)
}

open class CachingFinishedGameRepository(
    open val delegate: FinishedGameRepository,
    config: CacheConfiguration<GameId, Result<FinishedGame, GameQueryError>>,
) : FinishedGameRepository {
    override val url get() = delegate.url
    override fun urlOf(id: GameId) = delegate.urlOf(id)

    private val cache = InMemoryCache(config)

    override suspend fun getGame(id: GameId) = cache.getOrPut(id) { delegate.getGame(it) }
    override suspend fun getGlobalHistory(selector: FinishedGameSelector) = delegate.getGlobalHistory(selector)
    override suspend fun getProfileHistory(profile: ProfileId, selector: FinishedGameSelector) =
        delegate.getProfileHistory(profile, selector)
}
