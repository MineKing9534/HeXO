package de.mineking.hexo.hds.implementation.session

import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.game.model.session.SessionRepository
import de.mineking.hexo.game.model.session.SessionSelector
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.appendPathSegments
import de.mineking.hexo.hds.implementation.parseBodyOrNull
import de.mineking.hexo.hds.implementation.socket.GameCellPlace
import de.mineking.hexo.hds.implementation.socket.GameStateUpdated
import de.mineking.hexo.hds.implementation.socket.HdsSocketClient
import de.mineking.hexo.hds.implementation.socket.LobbyList
import de.mineking.hexo.hds.implementation.socket.LobbyRemoved
import de.mineking.hexo.hds.implementation.socket.LobbyUpdated
import de.mineking.hexo.hds.implementation.socket.SessionChatEvent
import de.mineking.hexo.hds.implementation.socket.SessionUpdated
import de.mineking.hexo.hds.implementation.socket.SessionWatchError
import de.mineking.hexo.hds.implementation.socket.SessionWatchStarted
import de.mineking.hexo.hds.implementation.utils.withLock
import de.mineking.hexo.utils.socketio.client.connectAwait
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.successIfNotNullOrElse
import io.ktor.client.call.body
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class SessionRepositoryImpl(private val client: HdsApiClient) : SessionRepository {
    override val url = "${client.publicUrl}/session"

    override val sessions = MutableStateFlow(emptyList<SessionSnapshot>())

    private val observationsLock = SynchronizedObject()

    // Nonterminal entries retain identity for this client, including across idle periods.
    // Evicting idle entries while callers retain their StateFlows would allow duplicate watches.
    private val observations = mutableMapOf<SessionId, SessionObservation>()

    private val requester = client.entityRequesterFactory.createEntityRequester<SessionId, SessionSnapshot?>(client.coroutineScope) { id ->
        val response = client.request("/session") {
            appendPathSegments(id.value)
        }

        response.parseBodyOrNull<SessionDto, SessionSnapshot> {
            RetrievedSessionImpl(client, it)
        }
    }

    private val listRequester = client.entityRequesterFactory.createEntityRequester<Unit, List<ListSessionImpl>>(client.coroutineScope) {
        val response = client.request("/sessions")
        val lobbies = response.body<List<LobbyInfoDto>>()

        lobbies.map { ListSessionImpl(client, it) }.sorted()
    }

    init {
        val socket = client.client.socketClient
        if (socket == null) {
            populateLobbyList()
        } else {
            socket.registerLobbyListeners()
            socket.registerSessionListeners()

            // Connect socket if sessions are observed
            client.coroutineScope.launch {
                sessions.subscriptionCount.first { it > 0 }
                socket.connectAwait()
            }
        }
    }

    private fun populateLobbyList() {
        client.coroutineScope.launch {
            sessions.value = listRequester.fetch(Unit)
        }
    }

    private fun HdsSocketClient.registerLobbyListeners() {
        listen<LobbyList> { (event) ->
            sessions.value = event.lobbies.map { ListSessionImpl(client, it) }.sorted()
        }
        listen<LobbyUpdated> { (event) ->
            val lobby = ListSessionImpl(client, event.data)
            sessions.update { known -> (known.filterNot { it.id == event.id } + lobby).sorted() }
        }
        listen<LobbyRemoved> { (event) ->
            sessions.update { known -> known.filterNot { it.id == event.id } }
        }
    }

    override suspend fun getSessions(selector: SessionSelector): QueryResult<SessionSnapshot> {
        val sessions = listRequester.fetch(Unit)
            .filter {
                val filter = selector.filter?.rated ?: return@filter true
                (it.gameOptions.mode is GameMode.Rated) == filter
            }

        val result = sessions
            .drop(selector.offset ?: 0)
            .take(selector.limit ?: Int.MAX_VALUE)

        return object : QueryResult<SessionSnapshot>, Flow<SessionSnapshot> by result.asFlow() {
            override val totalCount = sessions.size
        }
    }

    override suspend fun getSession(id: SessionId) = requester.fetch(id)
        .successIfNotNullOrElse(SessionNotFoundError)

    override fun observeSession(id: SessionId): StateFlow<EntityState<Session, SessionQueryError>> {
        check(client.client.socketClient != null) { "Cannot observe sessions without a SocketIO connection" }

        val observation = observationsLock.withLock {
            observations.getOrPut(id) {
                SessionObservation(client, id) { removeObservation(id, it) }
            }
        }
        // Lifecycle callbacks may acquire observationsLock, so start only after insertion and unlock.
        observation.start()
        return observation.flow
    }

    private fun removeObservation(id: SessionId, observation: SessionObservation) {
        observationsLock.withLock {
            if (observations[id] === observation) observations.remove(id)
        }
    }

    private fun observation(id: SessionId) = observationsLock.withLock { observations[id] }

    private fun HdsSocketClient.registerSessionListeners() {
        listen<SessionWatchStarted> { event ->
            observation(event.data.session.id)?.watchStarted(event.connectionId, event.data)
        }

        listen<SessionWatchError> { event ->
            observation(event.data.sessionId)?.watchFailed(event.connectionId, event.data.message)
        }

        listen<SessionUpdated> { event ->
            observation(event.data.sessionId)?.update(event.connectionId) { snapshot ->
                snapshot.copy(dto = snapshot.dto.copy(
                    state = event.data.session.state ?: snapshot.dto.state,
                    players = event.data.session.players ?: snapshot.dto.players,
                ))
            }
        }

        listen<GameCellPlace> { event ->
            observation(event.data.sessionId)?.update(event.connectionId) { snapshot ->
                snapshot.copy(gameState = event.data.state.copy(
                    cells = (snapshot.gameState.cells ?: emptyList()) + event.data.cell,
                    playerTiles = snapshot.gameState.playerTiles,
                ))
            }
        }

        listen<GameStateUpdated> { event ->
            observation(event.data.sessionId)?.update(event.connectionId) { snapshot ->
                snapshot.copy(gameState = event.data.gameState)
            }
        }

        listen<SessionChatEvent> { event ->
            observation(event.data.sessionId)?.update(event.connectionId) { session ->
                SessionSnapshot(
                    dto = session.dto.copy(chat = session.dto.chat.copy(messages = session.dto.chat.messages + event.data.message)),
                    gameState = session.gameState,
                )
            }
        }
    }
}
