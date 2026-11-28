package de.mineking.hexo.hds.implementation.tournament

import de.mineking.hexo.game.model.tournament.Tournament
import de.mineking.hexo.game.model.tournament.TournamentId
import de.mineking.hexo.game.model.tournament.TournamentNotFoundError
import de.mineking.hexo.game.model.tournament.TournamentQueryError
import de.mineking.hexo.game.model.tournament.TournamentRepository
import de.mineking.hexo.game.model.tournament.isTerminal
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.appendPathSegments
import de.mineking.hexo.hds.implementation.parseBodyOrNull
import de.mineking.hexo.hds.implementation.socket.TournamentUpdate
import de.mineking.hexo.hds.implementation.utils.withLock
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.successIfNotNullOrElse
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class TournamentRepositoryImpl(private val client: HdsApiClient) : TournamentRepository {
    override val url = "${client.publicUrl}/tournaments"

    init {
        client.client.socketClient?.listen<TournamentUpdate> { (event) ->
            val isObserved = cacheLock.withLock { event.tournamentId in cache }
            if (isObserved) {
                client.coroutineScope.launch {
                    val _ = getTournament(event.tournamentId)
                }
            }
        }
    }

    private val cacheLock = SynchronizedObject()
    private val cache = mutableMapOf<TournamentId, MutableStateFlow<EntityState<Tournament, TournamentQueryError>>>()

    private val requester = client.entityRequesterFactory.createEntityRequester<TournamentId, Tournament?>(client.coroutineScope) { id ->
        val response = client.request("/tournaments") {
            appendPathSegments(id.value)
        }
        val tournament = response.parseBodyOrNull<TournamentDto, Tournament> {
            TournamentImpl(client, it)
        }

        cacheLock.withLock {
            val state = tournament?.let { EntityState.Data(it) } ?: EntityState.Error(TournamentNotFoundError)
            cache[id]?.value = state

            if (tournament == null || tournament.status.isTerminal()) {
                cache -= id
            }
        }

        tournament
    }

    override suspend fun getTournament(id: TournamentId) = requester.fetch(id).successIfNotNullOrElse(TournamentNotFoundError)

    override fun observeTournament(id: TournamentId): StateFlow<EntityState<Tournament, TournamentQueryError>> {
        if (client.client.socketClient == null) error("Cannot observe tournaments without a SocketIO connection")

        var shouldStartFetch = false
        val flow = cacheLock.withLock {
            cache.getOrPut(id) {
                shouldStartFetch = true
                MutableStateFlow(EntityState.Loading)
            }
        }

        if (shouldStartFetch) {
            client.coroutineScope.launch {
                val tournament = getTournament(id)
                cacheLock.withLock {
                    flow.value = when {
                        tournament.isSuccess() -> EntityState.Data(tournament.value)
                        else -> EntityState.Error(TournamentNotFoundError)
                    }

                    if (!tournament.isSuccess() || tournament.value.status.isTerminal()) {
                        cache -= id
                    }
                }
            }
        }

        return flow
    }
}
