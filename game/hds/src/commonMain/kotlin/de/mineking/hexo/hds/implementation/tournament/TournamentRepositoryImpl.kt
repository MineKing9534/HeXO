package de.mineking.hexo.hds.implementation.tournament

import de.mineking.hexo.game.model.tournament.Tournament
import de.mineking.hexo.game.model.tournament.TournamentId
import de.mineking.hexo.game.model.tournament.TournamentNotFoundError
import de.mineking.hexo.game.model.tournament.TournamentQueryError
import de.mineking.hexo.game.model.tournament.TournamentRepository
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.appendPathSegments
import de.mineking.hexo.hds.implementation.parseBodyOrNull
import de.mineking.hexo.hds.implementation.socket.TournamentUpdate
import de.mineking.hexo.hds.implementation.utils.withLock
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.successIfNotNullOrElse
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.coroutines.flow.StateFlow

internal class TournamentRepositoryImpl(private val client: HdsApiClient) : TournamentRepository {
    override val url = "${client.publicUrl}/tournaments"

    private val observationsLock = SynchronizedObject()

    // Retain idle entries while callers can still hold their flows; evict only terminal ones.
    private val observations = mutableMapOf<TournamentId, TournamentObservation>()

    private val requester = client.entityRequesterFactory.createEntityRequester<TournamentId, Tournament?>(client.coroutineScope) { id ->
        val response = client.request("/tournaments") {
            appendPathSegments(id.value)
        }
        response.parseBodyOrNull<TournamentDto, Tournament> {
            TournamentImpl(client, it)
        }
    }

    init {
        client.client.socketClient?.listen<TournamentUpdate> { (event) ->
            val observation = observationsLock.withLock { observations[event.tournamentId] }
            observation?.refresh()
        }
    }

    override suspend fun getTournament(id: TournamentId) = requester.fetch(id)
        .successIfNotNullOrElse(TournamentNotFoundError)

    override fun observeTournament(id: TournamentId): StateFlow<EntityState<Tournament, TournamentQueryError>> {
        check(client.client.socketClient != null) { "Cannot observe tournaments without a SocketIO connection" }
        return observationsLock.withLock {
            observations.getOrPut(id) {
                TournamentObservation(client, requester, id) { removeObservation(id, it) }
            }
        }.also { it.start() }.flow
    }

    private fun removeObservation(id: TournamentId, observation: TournamentObservation) {
        observationsLock.withLock {
            if (observations[id] === observation) observations.remove(id)
        }
    }
}
