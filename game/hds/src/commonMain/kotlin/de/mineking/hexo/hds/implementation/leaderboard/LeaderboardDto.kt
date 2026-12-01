package de.mineking.hexo.hds.implementation.leaderboard

import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.hds.implementation.Instant
import kotlinx.serialization.Serializable

@Serializable
internal data class LeaderboardDto(
    val generatedAt: Instant,
    val nextRefreshAt: Instant,
    val players: List<LeaderboardEntryDto>,
)

@Serializable
internal data class LeaderboardEntryDto(
    val profileId: ProfileId,
    val discordId: DiscordUserId,
    val displayName: String,
    val image: String?,
    val elo: Int,
    val gamesPlayed: Int,
    val gamesWon: Int,
)
