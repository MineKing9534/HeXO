package de.mineking.hexo.game.model.leaderboard

import de.mineking.hexo.game.model.profile.ProfileGameStatistics
import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import kotlin.time.Instant

interface Leaderboard {
    val generatedAt: Instant
    val nextRefreshAt: Instant

    val entries: List<LeaderboardEntry>
}

interface LeaderboardEntry {
    val profile: ProfileSnapshot.Identified

    val rating: ProfileRating
    val totalGames: ProfileGameStatistics
}
