package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.appendPathSegments
import de.mineking.hexo.game.implementation.client.createPaginated
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketCreateRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketJoinRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyListEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyRemovedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.session.JoinSessionError
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.MutableSession
import de.mineking.hexo.game.model.session.MutableSessionRepository
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionFilter
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.game.model.session.SessionSelector
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.map
import io.ktor.client.call.body
import io.ktor.client.request.parameter
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

internal typealias SessionSocketClient = AbstractSocketIOClient<SessionSocketEvent, SessionSocketRequest>

internal fun preferSessionSnapshot(current: SessionSnapshot?, session: SessionSnapshot): SessionSnapshot {
    val revision = (session as? BaseSessionSnapshotImpl)?.revision ?: Long.MIN_VALUE
    val previousRevision = (current as? BaseSessionSnapshotImpl)?.revision ?: Long.MIN_VALUE
    val downgrade = current is Session && session !is Session &&
        (current as? BaseSessionSnapshotImpl)?.access == (session as? BaseSessionSnapshotImpl)?.access

    return if (revision < previousRevision || (revision == previousRevision && downgrade)) {
        current ?: session
    } else {
        session
    }
}

internal class SessionRepositoryImpl(
    private val client: HmdApiClient,
    private val socket: SessionSocketClient? = client.createSocketClient<SessionSocketEvent, SessionSocketRequest>("/sessions"),
) : MutableSessionRepository {
    private val lock = SynchronizedObject()
    private var cacheVersion = 0L

    override val url = "${client.publicUrl}/sessions"
    override val sessions: StateFlow<List<SessionSnapshot>>
        field = MutableStateFlow(emptyList())

    private val requester = client.entityRequesterFactory.createEntityRequester<SessionId, Result<SessionSnapshot, SessionQueryError>>(
        client.coroutineScope,
    ) { id ->
        val epoch = synchronized(lock) { cacheVersion }
        val response = client.request("/sessions") {
            appendPathSegments(id.value)
        }
        val data = response.body<Result<SessionDto, SessionQueryError>>()

        data.map {
            if (it.state is SessionStateDto.Closed) {
                val known = synchronized(lock) { observations.remove(it.id) }
                socket?.let { socket -> known?.acknowledge(socket.connectionId.value, it) }
            }
            remember(SessionSnapshotImpl.of(client, it), epoch)
        }
    }

    private val listRequester = client.entityRequesterFactory.createPaginated<Unit, SessionSnapshot, SessionFilter>(
        client = client,
        config = { _, filter ->
            appendPathSegments("sessions")
            parameter("rated", when (filter?.rated) {
                true -> "rated"
                false -> "unrated"
                null -> "all"
            })
        },
    ) { response ->
        response.body<QueryResultDto<SessionSummaryDto>>().map { SessionSnapshotImpl.of(client, it) }
    }

    private val observations = mutableMapOf<SessionId, SessionObservation>()

    private fun observation(id: SessionId): SessionObservation = synchronized(lock) {
        observations.getOrPut(id) { createObservation(id) }
    }

    init {
        if (socket == null) {
            client.coroutineScope.launch {
                getSessions().collect {}
            }
        } else {
            socket.registerSessionListeners()
            client.coroutineScope.launch {
                awaitProfileAuthentication()
                client.prepareSocketAuthentication()
                val _ = socket.connect()
            }
        }
    }

    private fun SessionSocketClient.registerSessionListeners() {
        listen<SessionSocketLobbyListEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                val incoming = event.data.sessions.map { SessionSnapshotImpl.of(client, it) }
                synchronized(lock) {
                    sessions.update { known -> reconcileLobbyList(known, incoming) }
                }
            }
        }
        listen<SessionSocketLobbyUpdatedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                remember(SessionSnapshotImpl.of(client, event.data.session))
            }
        }
        listen<SessionSocketLobbyRemovedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                removeSession(event.data.id)
            }
        }
        listen<SessionSocketUpdatedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                val target = synchronized(lock) { observations[event.data.session.id] }
                target?.update(event.connectionId, event.data.session)
            }
        }
    }

    private fun reconcileLobbyList(known: List<SessionSnapshot>, incoming: List<SessionSnapshot>): List<SessionSnapshot> {
        val previous = known.associateBy { it.id }
        val ordered = mutableListOf<SessionSnapshot>()
        val changedOrder = mutableListOf<SessionSnapshot>()

        for (session in incoming) {
            if (session.state is SessionState.Closed) continue
            val preferred = preferSessionSnapshot(previous[session.id], session)
            if (preferred.compareTo(session) == 0) {
                ordered.add(preferred)
            } else {
                changedOrder.add(preferred)
            }
        }

        // The server order remains valid except where a newer cached snapshot changes the sort key.
        changedOrder.forEach { ordered.insertOrdered(it) }
        return ordered
    }

    private fun MutableList<SessionSnapshot>.insertOrdered(session: SessionSnapshot) {
        val index = binarySearch(session).let { if (it < 0) -it - 1 else it }
        add(index, session)
    }

    @IgnorableReturnValue
    private fun remember(session: SessionSnapshot, expectedEpoch: Long? = null): SessionSnapshot {
        if (session.state is SessionState.Closed) {
            removeSession(session.id)
            return session
        }
        return synchronized(lock) {
            if (expectedEpoch != null && expectedEpoch != cacheVersion) return@synchronized session
            sessions.updateAndGet { known ->
                val preferred = preferSessionSnapshot(known.firstOrNull { it.id == session.id }, session)
                known.filterNot { it.id == session.id }.toMutableList().apply { insertOrdered(preferred) }
            }.first { it.id == session.id }
        }
    }

    override fun createSession(options: GameOptions) = sessionOperation<SessionQueryError>(
        id = null,
        request = SessionSocketCreateRequest(options),
        mapQueryError = { it },
    )

    override fun joinSession(id: SessionId) = sessionOperation<JoinSessionError>(
        id = id,
        request = SessionSocketJoinRequest(id),
        mapQueryError = {
            when (it) {
                is SessionNotFoundError -> SessionNotFoundError
            }
        },
    )

    private inline fun <reified E : IError> sessionOperation(
        id: SessionId?,
        request: SessionSocketRequest,
        noinline mapQueryError: (SessionQueryError) -> E,
    ): StateFlow<EntityState<JoinedSession, E>> {
        val operation = client.coroutineScope.async(start = CoroutineStart.LAZY) {
            val socket = connectedSocket()
            PendingSessionOperation(client.coroutineScope, socket, id, ::observation).await(mapQueryError) {
                socket.requestAwait<Result<SessionDto, E>>(request)
            }
        }

        return flow { emitAll(operation.await()) }
            .catch { cause -> if (cause is CancellationException) throw cause else emit(EntityState.Failed(cause)) }
            .stateIn(client.coroutineScope, SharingStarted.WhileSubscribed(0), EntityState.Loading)
    }

    private suspend fun connectedSocket(): SessionSocketClient {
        val socket = checkNotNull(socket) { "Creating or joining sessions requires a SocketIO connection" }
        awaitProfileAuthentication()
        if (!socket.connectionStarted) {
            client.prepareSocketAuthentication()
        }
        socket.connect().await()
        socket.connected.first { it }
        return socket
    }

    private suspend fun awaitProfileAuthentication() {
        if (!client.client.enableSocket) return

        val profileState = client.profileRepositoryImpl.currentProfile.first { it !is EntityState.Loading }
        if (profileState is EntityState.Failed) throw profileState.exception
    }

    override suspend fun getSessions(selector: SessionSelector): QueryResult<SessionSnapshot> {
        val epoch = synchronized(lock) { cacheVersion }
        val result = listRequester.fetchPaginated(Unit, selector)
        val entries = result.map { incoming ->
            val preferred = remember(incoming, epoch)
            if (preferred.compareTo(incoming) == 0) preferred else incoming
        }
        return object : QueryResult<SessionSnapshot>, Flow<SessionSnapshot> by entries {
            override val totalCount get() = result.totalCount
            override val errors get() = result.errors
        }
    }

    override suspend fun getSession(id: SessionId) = requester.fetch(id)

    override fun observeSession(id: SessionId): StateFlow<EntityState<MutableSession, SessionQueryError>> =
        observation(id).also { it.start() }.flow

    private fun createObservation(id: SessionId): SessionObservation {
        lateinit var observation: SessionObservation
        observation = SessionObservation(
            client,
            checkNotNull(socket) { "Cannot observe sessions without a SocketIO connection" },
            id,
            onUpdate = { remember(it) },
            onClosed = {
                synchronized(lock) {
                    if (observations[id] === observation) observations.remove(id)
                }
                removeSession(id)
            },
        )
        return observation
    }

    private fun removeSession(id: SessionId) {
        synchronized(lock) {
            cacheVersion++
            sessions.update { known -> known.filterNot { it.id == id } }
        }
    }
}
