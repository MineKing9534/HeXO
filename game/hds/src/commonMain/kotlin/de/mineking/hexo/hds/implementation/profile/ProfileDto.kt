@file:OptIn(ExperimentalSerializationApi::class)

package de.mineking.hexo.hds.implementation.profile

import de.mineking.hexo.game.model.profile.ProfileGameStatistics
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.ProfileRatingHistory
import de.mineking.hexo.game.model.profile.ProfileRatingHistoryPoint
import de.mineking.hexo.game.model.profile.ProfileStatistics
import de.mineking.hexo.hds.implementation.Duration
import de.mineking.hexo.hds.implementation.Instant
import de.mineking.hexo.hds.implementation.utils.JsonUnwrapSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Clock

internal object ProfileSerializer : JsonUnwrapSerializer<ProfileDto>(ProfileDto.generatedSerializer(), "user")

@KeepGeneratedSerializer
@Serializable(ProfileSerializer::class)
internal data class ProfileDto(
    val id: ProfileId,
    val discordId: String,
    val username: String,
    val image: String?,
    val registeredAt: Instant,
    val lastActiveAt: Instant,
)

@Serializable
internal data class ProfileStatisticsDto(
    val elo: Int,
    val worldRank: Int?,
    val eloHistory: ProfileEloHistoryDto,
    override val totalGames: ProfileGameStatisticsDto,
    @SerialName("rankedGames") override val ratedGames: ProfileGameStatisticsWithStreakDto,
) : ProfileStatistics {
    override val rating = object : ProfileRatingHistory {
        override val bucketSize = eloHistory.bucketSize
        override val history = eloHistory.points.map {
            ProfileRatingHistoryPoint(it.timestamp, ProfileRating(worldRank, it.elo))
        }

        override val current = ProfileRating(worldRank, elo)
        override val highest = history.maxByOrNull { it.rating.elo } ?: ProfileRatingHistoryPoint(Clock.System.now(), current)
    }
}

@Serializable
internal data class ProfileEloHistoryDto(
    @SerialName("bucketSizeMs") val bucketSize: Duration,
    val points: List<Point>,
) {
    @Serializable
    internal data class Point(
        val timestamp: Instant,
        val elo: Int,
    )
}

@Serializable
internal data class ProfileGameStatisticsDto(
    @SerialName("played") override val total: Int,
    override val won: Int,
    // HDS only supplies streaks for ranked games, so all-game streaks fall back to zero.
    override val currentWinStreak: Int = 0,
    override val longestWinStreak: Int = 0,
) : ProfileGameStatistics

@Serializable
internal data class ProfileGameStatisticsWithStreakDto(
    @SerialName("played") override val total: Int,
    override val won: Int,
    override val currentWinStreak: Int,
    override val longestWinStreak: Int,
) : ProfileGameStatistics
