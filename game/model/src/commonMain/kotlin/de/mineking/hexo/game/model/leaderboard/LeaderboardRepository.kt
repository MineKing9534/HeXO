package de.mineking.hexo.game.model.leaderboard

import de.mineking.hexo.game.model.profile.ProfileRating
import de.mineking.hexo.game.model.profile.id
import de.mineking.hexo.utils.coroutines.awaitBothOrOne
import kotlin.time.Instant

interface LeaderboardRepository {
    suspend fun getLeaderboard(): Leaderboard

    companion object Empty : LeaderboardRepository {
        private val leaderboard = object : Leaderboard {
            override val generatedAt = Instant.DISTANT_PAST
            override val nextRefreshAt = Instant.DISTANT_FUTURE

            override val entries = emptyList<LeaderboardEntry>()
        }

        override suspend fun getLeaderboard() = leaderboard
    }
}

operator fun LeaderboardRepository.plus(other: LeaderboardRepository) = object : LeaderboardRepository {
    override suspend fun getLeaderboard(): Leaderboard {
        val (firstBoard, secondBoard) = awaitBothOrOne(
            { this@plus.getLeaderboard() },
            { other.getLeaderboard() },
        )

        if (firstBoard == null) return checkNotNull(secondBoard)
        if (secondBoard == null) return firstBoard

        return object : Leaderboard {
            override val generatedAt = maxOf(firstBoard.generatedAt, secondBoard.generatedAt)
            override val nextRefreshAt = minOf(firstBoard.nextRefreshAt, secondBoard.nextRefreshAt)

            override val entries = (firstBoard.entries + secondBoard.entries)
                .distinctBy { it.profile.id }
                .sortedByDescending { it.rating.elo }
                .mapIndexed { index, entry ->
                    object : LeaderboardEntry by entry {
                        override val rating = ProfileRating(index + 1, entry.rating.elo)
                    }
                }
        }
    }
}
