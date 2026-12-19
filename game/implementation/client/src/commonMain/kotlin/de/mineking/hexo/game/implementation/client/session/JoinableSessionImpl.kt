package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.protocol.GameActionResponse
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketGameActionRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.AbortError
import de.mineking.hexo.game.model.session.ClaimWinError
import de.mineking.hexo.game.model.session.DrawAgreementError
import de.mineking.hexo.game.model.session.JoinableSession
import de.mineking.hexo.game.model.session.JoinedGameSession
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.game.model.session.PlaceTileError
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result

internal class JoinableSessionImpl private constructor(
    client: HmdApiClient,
    dto: SessionDto,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : SessionImpl(client, dto, socket), JoinableSession {
    override suspend fun join() = client.sessionRepository.joinSession(id)

    companion object {
        fun of(
            client: HmdApiClient,
            dto: SessionDto,
            socket: AbstractSocketIOClient<*, SessionSocketRequest>,
        ): JoinableSession = when (val state = dto.state) {
            is SessionStateDto.Game -> JoinableGameSessionImpl(client, dto, state, socket)
            else -> JoinableSessionImpl(client, dto, socket)
        }
    }
}

private class JoinableGameSessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
    state: SessionStateDto.Game,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : GameSessionImpl(client, dto, state, socket), JoinableSession {
    override suspend fun join() = client.sessionRepository.joinSession(id)
}

internal class JoinedSessionImpl private constructor(
    client: HmdApiClient,
    dto: SessionDto,
    playerId: PlayerId,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : SessionImpl(client, dto, socket), JoinedSession {
    override val self = players.first { it.id == playerId }
    override val state: JoinedSessionState.Lobby = JoinedLobbyStateImpl(id, socket, super.state as SessionState.Detailed.Lobby)

    companion object {
        fun of(
            client: HmdApiClient,
            dto: SessionDto,
            playerId: PlayerId,
            socket: AbstractSocketIOClient<*, SessionSocketRequest>,
        ): JoinedSession = when (val state = dto.state) {
            is SessionStateDto.Closed -> JoinedClosedSessionImpl(client, dto, playerId, socket)
            is SessionStateDto.Game -> JoinedGameSessionImpl(client, dto, state, playerId, socket)
            else -> JoinedSessionImpl(client, dto, playerId, socket)
        }
    }
}

private class JoinedClosedStateImpl(
    private val delegate: SessionState.Detailed.Closed,
) : JoinedSessionState.Closed, SessionState.Detailed.Closed by delegate

private class JoinedClosedSessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
    playerId: PlayerId,
    socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : SessionImpl(client, dto, socket), JoinedSession {
    override val self = players.firstOrNull { it.id == playerId } ?: throw MissingSessionPlayerException()
    override val state = JoinedClosedStateImpl(super.state as SessionState.Detailed.Closed)
}

internal class JoinedGameSessionImpl(
    client: HmdApiClient,
    dto: SessionDto,
    state: SessionStateDto.Game,
    playerId: PlayerId,
    private val socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : GameSessionImpl(client, dto, state, socket), JoinedGameSession {
    override val self = getPlayerById(playerId)

    override val state = when (val state = super.state) {
        is SessionState.Detailed.InGame -> JoinedInGameStateImpl(this, state)
        is SessionState.Detailed.Finished -> JoinedFinishedStateImpl(this, state)
    }

    internal suspend inline fun <reified Response : GameActionResponse<*, *>> request(
        action: SessionSocketGameActionRequest.GameRequestAction,
    ): Response = socket.requestSessionAction(id, action)
}

private suspend inline fun <reified Response : GameActionResponse<*, *>> AbstractSocketIOClient<*, SessionSocketRequest>.requestSessionAction(
    id: SessionId,
    action: SessionSocketGameActionRequest.GameRequestAction,
): Response = requestAwait<Response>(SessionSocketGameActionRequest(id, action))

private class JoinedLobbyStateImpl(
    private val id: SessionId,
    private val socket: AbstractSocketIOClient<*, SessionSocketRequest>,
    private val delegate: SessionState.Detailed.Lobby,
) : JoinedSessionState.Lobby, SessionState.Detailed.Lobby by delegate {
    override suspend fun ready(): Result<Unit, Nothing> = socket.requestSessionAction<GameActionResponse<Unit, Nothing>>(
        id,
        SessionSocketGameActionRequest.GameRequestAction.Ready,
    ).resultOrThrow()
}

/** The session changed or the caller no longer has a player seat. Refresh before retrying. */
class StaleSessionActionException : IllegalStateException("Session action is no longer valid")

private fun <T, E : IError> GameActionResponse<T, E>.resultOrThrow(): Result<T, E> = when (this) {
    is GameActionResponse.ActionResult -> result
    is GameActionResponse.SessionNotFound -> error("Session is no longer available")
    is GameActionResponse.StaleAction -> throw StaleSessionActionException()
}

private class JoinedInGameStateImpl(
    private val session: JoinedGameSessionImpl,
    private val delegate: SessionState.Detailed.InGame,
) : JoinedSessionState.Game.InGame, SessionState.Detailed.InGame by delegate {
    override suspend fun placeTile(coordinate: CellCoordinate): Result<Unit, PlaceTileError> {
        return session.request<GameActionResponse<Unit, PlaceTileError>>(
            SessionSocketGameActionRequest.GameRequestAction.PlaceTile(coordinate),
        ).resultOrThrow()
    }

    override suspend fun surrender(): Result<Unit, Nothing> {
        return session.request<GameActionResponse<Unit, Nothing>>(
            SessionSocketGameActionRequest.GameRequestAction.Surrender,
        ).resultOrThrow()
    }

    override suspend fun abort(): Result<Unit, AbortError> {
        return session.request<GameActionResponse<Unit, AbortError>>(
            SessionSocketGameActionRequest.GameRequestAction.Abort,
        ).resultOrThrow()
    }

    override suspend fun claimWin(): Result<Unit, ClaimWinError> {
        return session.request<GameActionResponse<Unit, ClaimWinError>>(
            SessionSocketGameActionRequest.GameRequestAction.ClaimWin,
        ).resultOrThrow()
    }

    override suspend fun requestDraw(): Result<Unit, DrawAgreementError> = drawAction(
        SessionSocketGameActionRequest.GameRequestAction.RequestDraw,
    )

    override suspend fun declineDraw(): Result<Unit, DrawAgreementError> = drawAction(
        SessionSocketGameActionRequest.GameRequestAction.DeclineDraw,
    )

    private suspend fun drawAction(
        action: SessionSocketGameActionRequest.GameRequestAction,
    ) = session.request<GameActionResponse<Unit, DrawAgreementError>>(action).resultOrThrow()
}

private class JoinedFinishedStateImpl(
    private val session: JoinedGameSessionImpl,
    private val delegate: SessionState.Detailed.Finished,
) : JoinedSessionState.Game.Finished, SessionState.Detailed.Finished by delegate {
    override suspend fun acceptRematch(): Result<Unit, Nothing> {
        return session.request<GameActionResponse<Unit, Nothing>>(
            SessionSocketGameActionRequest.GameRequestAction.AcceptRematch,
        ).resultOrThrow()
    }
}
