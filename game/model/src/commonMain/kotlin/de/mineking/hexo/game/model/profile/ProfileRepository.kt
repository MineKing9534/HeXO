package de.mineking.hexo.game.model.profile

import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.utils.coroutines.FirstSuccessStrategy
import de.mineking.hexo.utils.coroutines.awaitBothOrOne
import de.mineking.hexo.utils.coroutines.awaitFirstSuccess
import de.mineking.hexo.utils.types.EntityRepository
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.serialization.Serializable

@Serializable
sealed interface ProfileQueryError : IError

@Serializable
data object ProfileNotFoundError : ProfileQueryError

sealed interface ProfileIdentifier {
    data class Name(val name: String) : ProfileIdentifier
    data class Discord(val id: DiscordUserId) : ProfileIdentifier
}

interface ProfileRepository : EntityRepository<Profile, ProfileId> {
    suspend fun getProfileStatistics(id: ProfileIdentifier): Result<ProfileStatistics, ProfileQueryError>
    suspend fun getProfile(id: ProfileIdentifier): Result<ProfileWithStatistics, ProfileQueryError>

    suspend fun getProfilesByName(name: String): List<Profile>

    companion object Empty : ProfileRepository {
        override val url = ""

        override suspend fun getProfileStatistics(id: ProfileIdentifier) = Result.Error(ProfileNotFoundError)
        override suspend fun getProfile(id: ProfileIdentifier) = Result.Error(ProfileNotFoundError)
        override suspend fun getProfilesByName(name: String) = emptyList<Profile>()
    }
}

suspend fun ProfileRepository.getProfileByName(name: String) = getProfile(ProfileIdentifier.Name(name))
suspend fun ProfileRepository.getProfileByDiscord(id: DiscordUserId) = getProfile(ProfileIdentifier.Discord(id))

operator fun ProfileRepository.plus(other: ProfileRepository) = object : ProfileRepository {
    override val url = this@plus.url
    override fun urlOf(id: ProfileId) = this@plus.urlOf(id)

    override suspend fun getProfileStatistics(id: ProfileIdentifier) = awaitFirstSuccess(
        { this@plus.getProfileStatistics(id) },
        { other.getProfileStatistics(id) },
        strategy = FirstSuccessStrategy.INPUT_ORDER,
    )

    override suspend fun getProfile(id: ProfileIdentifier) = awaitFirstSuccess(
        { this@plus.getProfile(id) },
        { other.getProfile(id) },
        strategy = FirstSuccessStrategy.INPUT_ORDER,
    )

    override suspend fun getProfilesByName(name: String): List<Profile> {
        val (first, second) = awaitBothOrOne(
            { this@plus.getProfilesByName(name) },
            { other.getProfilesByName(name) },
        )

        return first.orEmpty() + second.orEmpty()
    }
}
