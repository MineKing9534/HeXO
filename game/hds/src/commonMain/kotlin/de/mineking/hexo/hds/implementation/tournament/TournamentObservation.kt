package de.mineking.hexo.hds.implementation.tournament

import de.mineking.hexo.game.model.tournament.Tournament
import de.mineking.hexo.game.model.tournament.TournamentId
import de.mineking.hexo.game.model.tournament.TournamentNotFoundError
import de.mineking.hexo.game.model.tournament.TournamentQueryError
import de.mineking.hexo.game.model.tournament.isTerminal
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.utils.types.EntityObservation
import de.mineking.hexo.utils.types.EntityRequester
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.ObservationUpdate
import de.mineking.hexo.utils.types.retryObservation
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}

internal class TournamentObservation(
    private val client: HdsApiClient,
    private val requester: EntityRequester<TournamentId, Tournament?>,
    private val id: TournamentId,
    onClosed: (TournamentObservation) -> Unit,
) {
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val observation = EntityObservation<Tournament, TournamentQueryError>(
        scope = client.coroutineScope,
        onClosed = {
            refreshRequests.close()
            onClosed(this)
        },
    )
    val flow = observation.flow

    init {
        observation.manage { observe() }
    }

    fun start() = observation.start()

    fun refresh() {
        refreshRequests.trySend(Unit)
    }

    private suspend fun observe() = coroutineScope {
        // Finished HTTP snapshots need no socket; start reconnect invalidations only for live data.
        val reconnects = launch(start = CoroutineStart.LAZY) {
            retryObservation(onFailure = observation::failed) { refreshOnReconnect() }
        }
        refresh()
        while (true) {
            refreshRequests.receive()
            val tournament = retryObservation(onFailure = { cause ->
                observation.failed(cause)
                logger.warn(cause) { "Could not fetch tournament ${id.value}; retrying" }
            }) { requester.fetch(id) }

            val terminal = tournament?.status?.isTerminal() == true

            observation.publish(ObservationUpdate(
                tournament?.let { EntityState.Data(it) } ?: EntityState.Error(TournamentNotFoundError),
                terminal = terminal,
            ))

            if (terminal) return@coroutineScope
            reconnects.start()
        }
    }

    private suspend fun refreshOnReconnect() {
        val socket = client.client.awaitSocketClient()
        socket.readyConnections.filterNotNull().collect { refresh() }
    }
}
