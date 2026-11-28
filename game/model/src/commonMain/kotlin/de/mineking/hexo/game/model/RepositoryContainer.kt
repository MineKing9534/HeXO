package de.mineking.hexo.game.model

import de.mineking.hexo.game.model.formation.FormationRepository
import de.mineking.hexo.game.model.formation.plus
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.plus
import de.mineking.hexo.game.model.leaderboard.LeaderboardRepository
import de.mineking.hexo.game.model.leaderboard.plus
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.plus
import de.mineking.hexo.game.model.session.SessionRepository
import de.mineking.hexo.game.model.session.plus
import de.mineking.hexo.game.model.tournament.TournamentRepository
import de.mineking.hexo.game.model.tournament.plus

interface RepositoryContainer {
    val formationRepository: FormationRepository
    val finishedGameRepository: FinishedGameRepository
    val leaderboardRepository: LeaderboardRepository
    val profileRepository: ProfileRepository
    val sessionRepository: SessionRepository
    val tournamentRepository: TournamentRepository

    companion object Empty : RepositoryContainer {
        override val formationRepository = FormationRepository.Empty
        override val finishedGameRepository = FinishedGameRepository.Empty
        override val leaderboardRepository = LeaderboardRepository.Empty
        override val profileRepository = ProfileRepository.Empty
        override val sessionRepository = SessionRepository.Empty
        override val tournamentRepository = TournamentRepository.Empty
    }
}

operator fun RepositoryContainer.plus(other: RepositoryContainer) = object : RepositoryContainer {
    override val formationRepository = this@plus.formationRepository + other.formationRepository
    override val finishedGameRepository = this@plus.finishedGameRepository + other.finishedGameRepository
    override val leaderboardRepository = this@plus.leaderboardRepository + other.leaderboardRepository
    override val profileRepository = this@plus.profileRepository + other.profileRepository
    override val sessionRepository = this@plus.sessionRepository + other.sessionRepository
    override val tournamentRepository = this@plus.tournamentRepository + other.tournamentRepository
}
