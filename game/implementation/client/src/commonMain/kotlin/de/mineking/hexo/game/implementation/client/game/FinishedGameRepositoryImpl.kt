package de.mineking.hexo.game.implementation.client.game

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.appendPathSegments
import de.mineking.hexo.game.implementation.client.createPaginated
import de.mineking.hexo.game.implementation.protocol.FinishedGameDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.FinishedGameFilter
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameNotFoundError
import de.mineking.hexo.game.model.game.GameQueryError
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.map
import io.ktor.client.call.body
import io.ktor.client.request.parameter

private val GAME_ID_PATTERN = Regex("g[0-9a-z]{16}")

internal class FinishedGameRepositoryImpl(private val client: HmdApiClient) : FinishedGameRepository {
    override val url = "${client.publicUrl}/games"

    private val requester = client.entityRequesterFactory
        .createEntityRequester<GameId, Result<FinishedGame, GameQueryError>>(client.coroutineScope) { id ->
            val response = client.request("/games") {
                appendPathSegments(id.value)
            }

            val data = response.body<Result<FinishedGameDto, GameQueryError>>()
            data.map { FinishedGameImpl(client, it) }
        }

    private val globalHistoryRequester = client.entityRequesterFactory.createPaginated<Unit, FinishedGameSnapshot, FinishedGameFilter>(
        client = client,
        config = { _, filter ->
            appendPathSegments("games")
            parameter("rated", filter.ratedParameter())
        },
    ) { response ->
        response.body<QueryResultDto<FinishedGameSnapshotDto>>().map { FinishedGameSnapshotImpl(client, it) }
    }

    private val profileHistoryRequester = client.entityRequesterFactory.createPaginated<ProfileId, FinishedGameSnapshot, FinishedGameFilter>(
        client = client,
        config = { scope, filter ->
            appendPathSegments("profiles", scope.value, "games")
            parameter("rated", filter.ratedParameter())
        },
    ) { response ->
        when (val result = response.body<Result<QueryResultDto<FinishedGameSnapshotDto>, ProfileQueryError>>()) {
            is Result.Success -> result.value.map { FinishedGameSnapshotImpl(client, it) }
            is Result.Error -> throw ProfileHistoryException(result.error)
        }
    }

    override suspend fun getGame(id: GameId): Result<FinishedGame, GameQueryError> {
        if (!id.value.matches(GAME_ID_PATTERN)) return Result.Error(GameNotFoundError)
        return requester.fetch(id)
    }

    override suspend fun getGlobalHistory(selector: FinishedGameSelector) = globalHistoryRequester.fetchPaginated(Unit, selector)

    override suspend fun getProfileHistory(profile: ProfileId, selector: FinishedGameSelector) = try {
        Result.Success(profileHistoryRequester.fetchPaginated(profile, selector))
    } catch (exception: ProfileHistoryException) {
        Result.Error(exception.error)
    }

    private class ProfileHistoryException(val error: ProfileQueryError) : RuntimeException()
}

private fun FinishedGameFilter?.ratedParameter() = when (this?.rated) {
    true -> "rated"
    false -> "unrated"
    null -> "all"
}
