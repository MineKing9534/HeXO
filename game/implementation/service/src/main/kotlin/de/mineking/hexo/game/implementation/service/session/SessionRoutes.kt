package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.game.implementation.protocol.GameActionResponse
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketChatMessageRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketCreateRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketGameActionRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketJoinRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyListEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyRemovedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketUnwatchRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketWatchRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.auth.user
import de.mineking.hexo.game.model.session.AbortError
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.ClaimWinError
import de.mineking.hexo.game.model.session.DrawAgreementError
import de.mineking.hexo.game.model.session.PlaceTileError
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionSelector
import de.mineking.hexo.game.model.session.rated
import de.mineking.hexo.utils.socketio.server.SocketIOEvent
import de.mineking.hexo.utils.socketio.server.SocketIOSession
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.socketio.server.socketIOSession
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.offset
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

internal fun Route.sessionRoutes(service: SessionService) {
    route("sessions") {
        install(createRouteScopedPlugin("SessionAuthentication") {
            onCall { call -> val _ = call.user<User>() }
        })

        sessionSocket(service)

        get {
            val selector = SessionSelector
                .offset(call.queryParameters["offset"]?.toInt())
                .limit(call.queryParameters["limit"]?.toInt())
                .rated(call.queryParameters["rated"].let {
                    when (it) {
                        "all" -> null
                        "rated" -> true
                        "unrated" -> false
                        else -> throw BadRequestException("Invalid rated filter '$it'")
                    }
                })

            call.user<User>().run {
                call.respond(service.getSessions(selector))
            }
        }

        route("{id}") {
            get {
                val id = SessionId(call.parameters.getOrFail("id"))
                val result = call.user<User>().run { service.getSessionDto(id) }

                call.respond(
                    status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.NotFound,
                    message = result,
                )
            }
        }
    }
}

private fun Route.sessionSocket(service: SessionService) {
    socketIOSession<SessionSocketRequest, SessionSocketEvent> {
        SessionConnection(service, this, call.user<User>()).run()
    }
}

private class SessionConnection(
    private val service: SessionService,
    private val socket: SocketIOSession<SessionSocketRequest, SessionSocketEvent>,
    private val user: User,
) {
    private val observed = ConcurrentHashMap.newKeySet<SessionId>()
    private val updateLock = Any()
    private val pending = mutableListOf<SessionUpdate>()
    private var initialized = false

    suspend fun run() = coroutineScope {
        val updates = launch(start = CoroutineStart.UNDISPATCHED) { collectUpdates() }
        try {
            initialize()
            socket.handleIncoming {
                handleRequest(this)
            }
        } finally {
            updates.cancel()
            withContext(NonCancellable) {
                user.run { service.disconnect(socket.id) }
            }
        }
    }

    private suspend fun collectUpdates() {
        service.updates.collect { update ->
            synchronized(updateLock) {
                if (initialized) sendUpdate(update) else pending += update
            }
        }
    }

    private suspend fun initialize() {
        // Subscribe before loading the list, then replay buffered updates so an older
        // list cannot erase a concurrent creation or resurrect a removed session.
        val sessions = user.run { service.getSessions().entries }
        socket.send(SessionSocketLobbyListEvent(sessions))
        synchronized(updateLock) {
            pending.forEach { sendUpdate(it) }
            pending.clear()
            initialized = true
        }
    }

    private fun sendUpdate(update: SessionUpdate) {
        when (update) {
            is SessionUpdate.LobbyRemoved -> socket.send(SessionSocketLobbyRemovedEvent(update.sessionId))
            is SessionUpdate.Update -> {
                if (update.sessionId in observed) {
                    val session = update.updateFor(user)
                    socket.send(SessionSocketUpdatedEvent(session))
                    if (session.state is SessionStateDto.Closed) observed.remove(update.sessionId)
                }
            }
            is SessionUpdate.LobbyUpdated -> {
                socket.send(SessionSocketLobbyUpdatedEvent(update.updateFor(user)))
            }
        }
    }

    private suspend fun <E : IError> subscribe(
        operation: suspend (SocketId) -> Result<ServerSession, E>,
    ): Result<SessionDto, E> {
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            val result = operation(socket.id)
            // Register before the acknowledgement is sent so every subsequent publication
            // is routed to this socket. Publications during the operation itself are redundant
            // with the full DTO returned in the acknowledgement.
            if (result.isSuccess()) observed += result.value.id
            user.run { result.map { it.toDto() } }.also { snapshot ->
                if (snapshot.isSuccess() && snapshot.value.state is SessionStateDto.Closed) {
                    observed.remove(snapshot.value.id)
                }
            }
        }
    }

    private suspend fun handleRequest(frame: SocketIOEvent<SessionSocketRequest>) = user.run {
        when (val data = frame.data) {
            is SessionSocketCreateRequest -> {
                val result = subscribe { connection ->
                    service.createAndJoinSession(data.options, connection)
                }
                frame.acknowledge { result }
            }

            is SessionSocketJoinRequest -> {
                val result = subscribe { connection ->
                    service.joinSession(data.id, connection)
                }
                frame.acknowledge { result }
            }

            is SessionSocketWatchRequest -> {
                val live = subscribe { connection ->
                    val session = service.getSession(data.id)
                    if (session.isSuccess()) {
                        session.value.observe(connection).map { session.value }
                    } else {
                        session
                    }
                }
                val result = if (live.isSuccess()) live else service.getSessionDto(data.id)
                frame.acknowledge { result }
            }

            is SessionSocketUnwatchRequest -> {
                if (observed.remove(data.id)) {
                    val session = service.getSession(data.id)
                    if (session.isSuccess()) session.value.disconnect(socket.id)
                }
            }

            is SessionSocketChatMessageRequest -> {
                val session = service.getSession(data.id)
                val result = if (data.id in observed && session.isSuccess()) {
                    session.value.sendMessage(data.content)
                } else {
                    Result.Error(CannotSendMessageError)
                }
                frame.acknowledge { result }
            }

            is SessionSocketGameActionRequest -> {
                val session = service.getSession(data.id)
                if (!session.isSuccess()) {
                    frame.acknowledge<GameActionResponse<Unit, PlaceTileError>> { GameActionResponse.SessionNotFound }
                } else {
                    try {
                        session.value.handleAction(frame, data.action)
                    } catch (_: InvalidSessionStateException) {
                        frame.acknowledge<GameActionResponse<Unit, Nothing>> { GameActionResponse.StaleAction }
                    }
                }
            }
        }
    }
}

context(_: User)
private suspend fun ServerSession.handleAction(
    frame: SocketIOEvent<*>,
    action: SessionSocketGameActionRequest.GameRequestAction,
) {
    when (action) {
        is SessionSocketGameActionRequest.GameRequestAction.Ready -> {
            withState<ServerSessionState.Lobby> {
                val result = ready()
                frame.acknowledge<GameActionResponse<Unit, Nothing>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.PlaceTile -> {
            withState<ServerSessionState.InGame> {
                val result = placeTile(action.coordinate)
                frame.acknowledge<GameActionResponse<Unit, PlaceTileError>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.Abort -> {
            withState<ServerSessionState.InGame> {
                val result = abort()
                frame.acknowledge<GameActionResponse<Unit, AbortError>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.ClaimWin -> {
            withState<ServerSessionState.InGame> {
                val result = claimWin()
                frame.acknowledge<GameActionResponse<Unit, ClaimWinError>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.RequestDraw -> {
            withState<ServerSessionState.InGame> {
                val result = requestDraw()
                frame.acknowledge<GameActionResponse<Unit, DrawAgreementError>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.DeclineDraw -> {
            withState<ServerSessionState.InGame> {
                val result = declineDraw()
                frame.acknowledge<GameActionResponse<Unit, DrawAgreementError>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.Surrender -> {
            withState<ServerSessionState.InGame> {
                val result = surrender()
                frame.acknowledge<GameActionResponse<Unit, Nothing>> { GameActionResponse.ActionResult(result) }
            }
        }
        is SessionSocketGameActionRequest.GameRequestAction.AcceptRematch -> {
            withState<ServerSessionState.Finished> {
                val result = acceptRematch()
                frame.acknowledge<GameActionResponse<Unit, Nothing>> { GameActionResponse.ActionResult(result) }
            }
        }
    }
}
