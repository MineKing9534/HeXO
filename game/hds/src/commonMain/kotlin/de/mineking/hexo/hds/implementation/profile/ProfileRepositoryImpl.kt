package de.mineking.hexo.hds.implementation.profile

import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileIdentifier
import de.mineking.hexo.game.model.profile.ProfileNotFoundError
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileStatistics
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.appendPathSegments
import de.mineking.hexo.hds.implementation.parseBodyOrNull
import de.mineking.hexo.utils.coroutines.awaitBothInternal
import de.mineking.hexo.utils.types.EntityRequestException
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.flatMap
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.orNull
import de.mineking.hexo.utils.types.successIfNotNullOrElse
import io.ktor.client.call.body
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable

private val PROFILE_ID_PATTERN = Regex("[0-9a-f]{24}")

internal class ProfileRepositoryImpl(internal val client: HdsApiClient) : ProfileRepository {
    override val url = "${client.publicUrl}/profile"

    private val statisticsRequester =
        client.entityRequesterFactory.createEntityRequester<ProfileId, ProfileStatistics?>(client.coroutineScope) { id ->
            val response = client.request("/profiles") {
                appendPathSegments(id.value, "statistics")
            }

            @Serializable
            data class Response(val statistics: ProfileStatisticsDto)

            response.parseBodyOrNull<Response, ProfileStatistics> { it.statistics }
        }

    private val requester =
        client.entityRequesterFactory.createEntityRequester<ProfileIdentifier, ProfileWithStatistics?>(client.coroutineScope) { id ->
            awaitBothInternal(
                first = {
                    client.request("/profiles") {
                        when (id) {
                            is ProfileId -> appendPathSegments(id.value)
                            is ProfileIdentifier.Discord -> appendPathSegments("by-discord", "${id.id.value}")
                            else -> error("Unsupported ProfileIdentifier")
                        }
                    }.parseBodyOrNull<ProfileDto, ProfileDto> { it }.successIfNotNullOrElse(ProfileNotFoundError as ProfileQueryError)
                },
                second = { profile ->
                    when (id) {
                        is ProfileId -> getProfileStatistics(id)
                        else -> profile.await().flatMap { getProfileStatistics(it.id) }
                    }
                },
            ).map { (profile, statistics) ->
                ProfileWithStatisticsImpl(client, profile, statistics)
            }.orNull()
        }

    private val searchRequester = client.entityRequesterFactory.createEntityRequester<String, List<Profile>>(client.coroutineScope) { name ->
        if (name.length <= 1) return@createEntityRequester emptyList()

        val response = client.request("/users/search") {
            parameter("q", name)
        }

        @Serializable
        data class Response(val users: List<ProfileDto>)

        if (!response.status.isSuccess()) throw EntityRequestException(response.bodyAsText())
        response.body<Response>().users.map {
            ProfileImpl(client, it)
        }
    }

    override suspend fun getProfileStatistics(id: ProfileIdentifier): Result<ProfileStatistics, ProfileQueryError> {
        if (id is ProfileId && !id.value.matches(PROFILE_ID_PATTERN)) return Result.Error(ProfileNotFoundError)
        return when (id) {
            is ProfileId -> statisticsRequester.fetch(id).successIfNotNullOrElse(ProfileNotFoundError)
            else -> getProfile(id).map { it.statistics }
        }
    }

    override suspend fun getProfile(id: ProfileIdentifier): Result<ProfileWithStatistics, ProfileQueryError> {
        if (id is ProfileId && !id.value.matches(PROFILE_ID_PATTERN)) return Result.Error(ProfileNotFoundError)
        return when (id) {
            is ProfileIdentifier.Name -> getProfilesByName(id.name)
                .firstOrNull { it.displayName == id.name }
                ?.withStatistics()
            is ProfileId -> requester.fetch(id)
            else -> requester.fetch(id)
        }.successIfNotNullOrElse(ProfileNotFoundError)
    }

    override suspend fun getProfilesByName(name: String) = searchRequester.fetch(name)
}
