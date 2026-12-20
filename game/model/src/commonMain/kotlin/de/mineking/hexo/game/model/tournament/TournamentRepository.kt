package de.mineking.hexo.game.model.tournament

import de.mineking.hexo.utils.coroutines.awaitFirstSuccess
import de.mineking.hexo.utils.coroutines.firstSuccessOf
import de.mineking.hexo.utils.types.EntityRepository
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface TournamentQueryError : IError
data object TournamentNotFoundError : TournamentQueryError

interface TournamentRepository : EntityRepository<Tournament, TournamentId> {
    suspend fun getTournament(id: TournamentId): Result<Tournament, TournamentQueryError>
    fun observeTournament(id: TournamentId): StateFlow<EntityState<Tournament, TournamentQueryError>>

    companion object Empty : TournamentRepository {
        override val url = ""

        override suspend fun getTournament(id: TournamentId) = Result.Error(TournamentNotFoundError)
        override fun observeTournament(id: TournamentId) = MutableStateFlow(EntityState.Error(TournamentNotFoundError)).asStateFlow()
    }
}

operator fun TournamentRepository.plus(other: TournamentRepository) = object : TournamentRepository {
    override val url = this@plus.url
    override fun urlOf(id: TournamentId) = this@plus.urlOf(id)

    override suspend fun getTournament(id: TournamentId) = awaitFirstSuccess(
        { this@plus.getTournament(id) },
        { other.getTournament(id) },
    )

    override fun observeTournament(id: TournamentId) = firstSuccessOf(
        { this@plus.observeTournament(id) },
        { other.observeTournament(id) },
    )
}
