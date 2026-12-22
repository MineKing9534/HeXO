package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.game.model.profile.ProfileGameStatistics
import de.mineking.hexo.game.model.profile.ProfileGameStatisticsWithStreak
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.ProfileRatingHistory
import de.mineking.hexo.game.model.profile.ProfileRatingHistoryPoint
import de.mineking.hexo.game.model.profile.ProfileStatistics
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Serializable
data class ProfileReferenceDto(
    val id: ProfileId?,
    val discordId: DiscordUserId?,
    val displayName: String,
    val avatarUrl: String?,
)

@Serializable
data class ProfileDto(
    val id: ProfileId,
    val discordId: DiscordUserId?,
    val displayName: String,
    val avatarUrl: String?,
    val registeredAt: Instant,
    val statistics: ProfileStatisticsDto? = null,
)

@Serializable
data class ProfileStatisticsDto(
    override val totalGames: ProfileGameStatisticsDto,
) : ProfileStatistics {
    @Transient
    override val ratedGames = object : ProfileGameStatisticsWithStreak {
        override val currentWinStreak = 0
        override val longestWinStreak = 0
        override val total = 0
        override val won = 0
    }

    @Transient
    override val rating: ProfileRatingHistory = DummyRatingHistory()
}

private class DummyRatingHistory : ProfileRatingHistory {
    override val current = ProfileRating(null, 1000)
    override val highest = ProfileRatingHistoryPoint(Clock.System.now(), current)

    override val bucketSize = 1.hours
    override val history = listOf(highest)
}

@Serializable
data class ProfileGameStatisticsDto(
    override val total: Int,
    override val won: Int,
) : ProfileGameStatistics
