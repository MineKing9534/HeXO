package de.mineking.hexo.game.implementation.client.profile

import de.mineking.hexo.game.implementation.client.AuthenticationException
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.appendPathSegments
import de.mineking.hexo.game.implementation.protocol.ProfileDto
import de.mineking.hexo.game.implementation.protocol.ProfileStatisticsDto
import de.mineking.hexo.game.model.profile.Profile
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileIdentifier
import de.mineking.hexo.game.model.profile.ProfileNotFoundError
import de.mineking.hexo.game.model.profile.ProfileQueryError
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileStatistics
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.loadResult
import de.mineking.hexo.utils.types.map
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val logger = KotlinLogging.logger {}
private val PROFILE_ID_PATTERN = Regex("p[0-9a-z]{8}")

interface HmdProfileRepository : ProfileRepository {
    val currentProfile: StateFlow<EntityState<Profile, ProfileQueryError>>

    override suspend fun getProfile(id: ProfileIdentifier): Result<ProfileWithStatistics, ProfileQueryError>
    override suspend fun getProfilesByName(name: String): List<Profile>
}

internal class ProfileRepositoryImpl(
    private val client: HmdApiClient,
) : HmdProfileRepository {
    private val currentProfileUpdateLock = Mutex()

    override val url = "${client.publicUrl}/profiles"

    override val currentProfile: StateFlow<EntityState<Profile, ProfileQueryError>>
        field = MutableStateFlow<EntityState<Profile, ProfileQueryError>>(EntityState.Loading)

    init {
        client.client.httpClient.launch {
            updateCurrentProfile()
        }
    }

    private val requester = client.entityRequesterFactory
        .createEntityRequester<ProfileIdentifier, Result<ProfileWithStatistics, ProfileQueryError>>(client.coroutineScope) { id ->
            client.request("/profiles") {
                bindProfileId(id)
            }.body<Result<ProfileDto, ProfileQueryError>>()
                .map { ProfileImpl(client, it).withStatistics() }
        }

    private val statisticsRequester = client.entityRequesterFactory
        .createEntityRequester<ProfileIdentifier, Result<ProfileStatistics, ProfileQueryError>>(client.coroutineScope) { id ->
            client.request("/profiles") {
                bindProfileId(id)
                appendPathSegments("statistics")
            }.body<Result<ProfileStatisticsDto, ProfileQueryError>>()
        }

    private val searchRequester = client.entityRequesterFactory.createEntityRequester<String, List<Profile>>(client.coroutineScope) { name ->
        if (name.isBlank()) return@createEntityRequester emptyList()

        client.request("/profiles") { parameter("name", name) }
            .body<List<ProfileDto>>()
            .map { ProfileImpl(client, it) }
    }

    private suspend fun fetchCurrentProfile(): Result<Profile, ProfileQueryError> {
        val response = try {
            client.request("/profiles/@me")
        } catch (_: AuthenticationException) {
            return Result.Error(ProfileNotFoundError)
        }

        return response.body<Result<ProfileDto, ProfileQueryError>>()
            .map { ProfileImpl(client, it) }
    }

    internal suspend fun updateCurrentProfile() {
        currentProfileUpdateLock.withLock {
            currentProfile.loadResult(
                onFailure = { logger.warn(it) { "Failed to fetch current profile" } },
                request = { fetchCurrentProfile() },
            )
        }
    }

    override suspend fun getProfile(id: ProfileIdentifier): Result<ProfileWithStatistics, ProfileQueryError> {
        if (id is ProfileId && !id.value.matches(PROFILE_ID_PATTERN)) return Result.Error(ProfileNotFoundError)
        return requester.fetch(id)
    }

    override suspend fun getProfileStatistics(id: ProfileIdentifier): Result<ProfileStatistics, ProfileQueryError> {
        if (id is ProfileId && !id.value.matches(PROFILE_ID_PATTERN)) return Result.Error(ProfileNotFoundError)
        return statisticsRequester.fetch(id)
    }

    override suspend fun getProfilesByName(name: String) = searchRequester.fetch(name)
}

private fun HttpRequestBuilder.bindProfileId(id: ProfileIdentifier) {
    when (id) {
        is ProfileId -> appendPathSegments(id.value)
        is ProfileIdentifier.Discord -> appendPathSegments("by-discord", "${id.id.value}")
        is ProfileIdentifier.Name -> appendPathSegments("by-name", id.name)
    }
}
