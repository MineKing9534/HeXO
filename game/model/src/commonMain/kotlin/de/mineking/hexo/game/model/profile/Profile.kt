package de.mineking.hexo.game.model.profile

import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.game.model.DataProvider
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.utils.types.Entity
import de.mineking.hexo.utils.types.EntityId
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.orThrow
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.time.Duration
import kotlin.time.Instant

const val DEFAULT_PROFILE_AVATAR_URL = "https://cdn.discordapp.com/embed/avatars/1.png"

@JvmInline
@Serializable
value class ProfileId(override val value: String) : EntityId, ProfileIdentifier

interface ProfileReference {
    val id: ProfileId

    suspend fun retrieve(): ProfileWithStatistics
    suspend fun retrieveGames(selector: FinishedGameSelector = Selector): QueryResult<FinishedGameSnapshot>
}

@Suppress("FunctionNaming")
fun ProfileReference(
    repository: ProfileRepository,
    gameRepository: FinishedGameRepository,
    id: ProfileId,
) = object : ProfileReference {
    override val id = id

    override suspend fun retrieve() = repository.getProfile(id)
        .orThrow { EntityNotFoundException() }

    override suspend fun retrieveGames(selector: FinishedGameSelector) = gameRepository.getProfileHistory(id, selector)
        .orThrow { EntityNotFoundException() }
}

sealed interface ProfileSnapshot {
    val displayName: String
    val avatarUrl: String?
    val discordId: DiscordUserId?

    val reference: ProfileReference?

    interface Identified : ProfileSnapshot {
        override val reference: ProfileReference
    }

    interface Anonymous : ProfileSnapshot {
        override val reference: Nothing? get() = null
    }
}

val ProfileSnapshot.Identified.id get() = reference.id
val ProfileSnapshot.id get() = reference?.id

@Suppress("FunctionNaming")
fun ProfileSnapshot(
    reference: ProfileReference,
    displayName: String,
    avatarUrl: String?,
    discordId: DiscordUserId?,
) = object : ProfileSnapshot.Identified {
    override val reference = reference
    override val displayName = displayName
    override val avatarUrl = avatarUrl
    override val discordId = discordId
}

@Suppress("FunctionNaming")
fun ProfileSnapshot(
    reference: ProfileReference?,
    displayName: String,
    avatarUrl: String?,
    discordId: DiscordUserId?,
) = when (reference) {
    null -> object : ProfileSnapshot.Anonymous {
        override val displayName = displayName
        override val avatarUrl = avatarUrl
        override val discordId = discordId
    }
    else -> ProfileSnapshot(reference, displayName, avatarUrl, discordId)
}

interface Profile : Entity<ProfileId>, ProfileSnapshot.Identified {
    override val id: ProfileId
    override val url: String
    val provider: DataProvider? get() = null
    val registeredAt: Instant

    override val reference get() = object : ProfileReference {
        override val id = this@Profile.id

        override suspend fun retrieve() = this@Profile.withStatistics()
        override suspend fun retrieveGames(selector: FinishedGameSelector) = this@Profile.retrieveGames(selector)
    }

    suspend fun retrieveStatistics(forceUpdate: Boolean = false): ProfileStatistics
    suspend fun withStatistics(forceUpdate: Boolean = false): ProfileWithStatistics

    suspend fun retrieveGames(selector: FinishedGameSelector = Selector): QueryResult<FinishedGameSnapshot>
}

interface ProfileWithStatistics : Profile {
    val statistics: ProfileStatistics
}

interface ProfileStatistics {
    val rating: ProfileRatingHistory?

    val totalGames: ProfileGameStatistics
    val ratedGames: ProfileGameStatistics
}

interface ProfileGameStatistics {
    val total: Int
    val won: Int

    val currentWinStreak: Int
    val longestWinStreak: Int

    val winRate get() = if (total != 0) won.toDouble() / total else 0.0
}

@Suppress("FunctionNaming")
fun ProfileGameStatistics(
    total: Int,
    won: Int,
    currentWinStreak: Int,
    longestWinStreak: Int,
) = object : ProfileGameStatistics {
    override val total = total
    override val won = won
    override val currentWinStreak = currentWinStreak
    override val longestWinStreak = longestWinStreak
}

interface ProfileRatingHistory {
    val current: ProfileRating
    val highest: ProfileRatingHistoryPoint

    val bucketSize: Duration
    val history: List<ProfileRatingHistoryPoint>
}

data class ProfileRatingHistoryPoint(
    val timestamp: Instant,
    val rating: ProfileRating,
)

data class ProfileRating(
    val worldRank: Int?,
    val elo: Int,
)
