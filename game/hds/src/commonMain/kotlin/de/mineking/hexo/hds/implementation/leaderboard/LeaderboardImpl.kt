package de.mineking.hexo.hds.implementation.leaderboard

import de.mineking.hexo.game.model.leaderboard.Leaderboard
import de.mineking.hexo.game.model.leaderboard.LeaderboardEntry
import de.mineking.hexo.game.model.profile.ProfileGameStatistics
import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.hds.implementation.HdsApiClient

internal class LeaderboardImpl(
    private val client: HdsApiClient,
    dto: LeaderboardDto,
) : Leaderboard {
    override val generatedAt = dto.generatedAt
    override val nextRefreshAt = dto.nextRefreshAt

    override val entries = dto.players.mapIndexed { index, entry ->
        LeaderboardEntryImpl(client, entry, rank = index + 1)
    }
}

internal class LeaderboardEntryImpl(
    client: HdsApiClient,
    dto: LeaderboardEntryDto,
    rank: Int,
) : LeaderboardEntry {
    override val profile = ProfileSnapshot(
        reference = ProfileReference(client.profileRepository, client.finishedGameRepository, dto.profileId),
        discordId = dto.discordId,
        displayName = dto.displayName,
        avatarUrl = dto.image,
    )

    override val rating = ProfileRating(rank, dto.elo)
    override val totalGames = ProfileGameStatistics(dto.gamesPlayed, dto.gamesWon, 0, 0)
}
