package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.database.NanoId
import de.mineking.hexo.game.implementation.protocol.FinishedGamePlayerDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.GameMoveDto
import de.mineking.hexo.game.implementation.protocol.GameStateDto
import de.mineking.hexo.game.implementation.protocol.PlayerClockDto
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDrawOfferStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionStateTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameTable
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.JoinSessionError
import de.mineking.hexo.game.model.session.NoEmptySeatError
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionCreation
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.utils.coroutines.LockContext
import de.mineking.hexo.utils.coroutines.withLock
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class InvalidSessionStateException : RuntimeException()

internal class ServerSession(
    val id: SessionId,
    private val service: SessionService,
    val options: GameOptions,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) : SessionCreation {
    private val lock = Mutex()
    private val chat = ServerSessionChat(clock)
    override val createdAt = clock.now()
    override var startedAt: Instant? = null
        private set
    private val players = mutableMapOf<SessionMemberId, ServerSessionPlayer>()
    private val disconnectJobs = mutableMapOf<ServerSessionPlayer, Job>()
    private var state: ServerSessionState = ServerSessionState.Lobby(this, scope)
    private val games = mutableListOf<FinishedGameSnapshotDto>()
    private val closed get() = state is ServerSessionState.Closed
    private var revision = 0L
    private var lastLobbySummary: SessionSummaryDto? = null
    private var previousFirstPlayerColor: CellOwner? = null

    context(expected: ServerSessionState)
    internal suspend fun <T> withUnchangedState(block: suspend context(LockContext) () -> T): T? = updateLifecycle {
        if (closed || expected !== state) return@updateLifecycle null
        block()
    }

    context(_: LockContext)
    fun addDrawOfferMessage(playerId: PlayerId, timestamp: Instant) = chat.addDrawOffer(playerId, timestamp)

    context(_: LockContext)
    fun resolveDrawOfferMessage(id: SessionChatMessageId, status: SessionChatDrawOfferStatusDto) =
        chat.resolveDrawOffer(id, status)

    context(_: LockContext)
    fun startNewGame() {
        if (closed) throw InvalidSessionStateException()

        state.stop()
        val firstPlayerColor = chooseFirstPlayerColor()
        val game = ServerSessionState.InGame(this, GameTable.generateId(), firstPlayerColor, clock, scope)
        state = game
        startedAt = clock.now()
        game.start()
    }

    private fun chooseFirstPlayerColor(): CellOwner {
        fun random() = CellOwner.entries[Random.nextInt(CellOwner.entries.size)]

        return when (options.firstPlayer) {
            FirstPlayer.Host -> CellOwner.X
            FirstPlayer.Guest -> CellOwner.O
            FirstPlayer.Random -> random()
            FirstPlayer.Alternate -> previousFirstPlayerColor?.other ?: random()
        }.also {
            previousFirstPlayerColor = it
        }
    }

    context(_: LockContext)
    suspend fun finishWith(reason: GameFinishReason, winner: Player?) {
        val currentState = checkNotNull(state as? ServerSessionState.InGame)
        val result = GameResult(
            winner = winner,
            duration = clock.now() - checkNotNull(startedAt),
            reason = reason,
        )

        currentState.stop()
        currentState.resolveDrawOffer(reason)
        val finishedGame = finishedGameSnapshot(currentState, result)
        chat.addGameEnded(finishedGame, clock.now())

        state = ServerSessionState.Finished(this, currentState.id, currentState.position, currentState.gameClock, result, scope)

        withContext(NonCancellable) {
            try {
                recordFinishedGame(currentState, result, finishedGame)
            } finally {
                // Publish only after persistence, but keep the game terminal even if storage fails.
                onChanged()
                if (noConnectedPlayers()) closeLocked()
            }
        }
    }

    context(_: LockContext)
    private fun finishedGameSnapshot(game: ServerSessionState.InGame, result: GameResult) = FinishedGameSnapshotDto(
        id = game.id,
        sessionId = id,
        startedAt = checkNotNull(startedAt),
        options = options,
        result = result.toDto(),
        players = players.values.map { player ->
            FinishedGamePlayerDto(player.id, player.toDto(null).profile, player.color)
        },
        moveCount = game.position.moves.size,
    )

    context(_: LockContext)
    private suspend fun recordFinishedGame(
        game: ServerSessionState.InGame,
        result: GameResult,
        snapshot: FinishedGameSnapshotDto,
    ) {
        if (game.canAbort()) return

        service.gameRepository.recordGame(
            game.id,
            id,
            checkNotNull(startedAt),
            options,
            result,
            players.values.toList(),
            game.position.moves,
        )
        games.add(0, snapshot)
    }

    context(user: User)
    suspend fun join(connection: SocketId): Result<Unit, JoinSessionError> = lock.withLock {
        if (closed) return@withLock Result.Error(SessionNotFoundError)

        if (connectMember(user, connection)) return@withLock Result.Success(Unit)
        if (players.size >= 2) return@withLock Result.Error(NoEmptySeatError)

        players[user.sessionMemberId] = createPlayer(user).also { it.connect(connection) }

        onChanged()
        Result.Success(Unit)
    }

    context(user: User)
    suspend fun sendMessage(content: String): Result<Unit, CannotSendMessageError> = lock.withLock {
        if (closed) return@withLock Result.Error(CannotSendMessageError)

        val player = players[user.sessionMemberId]
        val type = player?.let { SessionChatParticipantTypeDto.Player(it.id) } ?: SessionChatParticipantTypeDto.Spectator

        return chat.send(user.sessionMemberId, content, type, player?.profile ?: createProfile(user))
            .also {
                if (it.isSuccess()) onChanged()
            }
    }

    // Observing reconnects an existing seat, but must never allocate one.
    context(user: User)
    suspend fun observe(connection: SocketId) = lock.withLock {
        if (closed) return@withLock Result.Error(SessionNotFoundError)
        connectMember(user, connection)
        Result.Success(Unit)
    }

    @IgnorableReturnValue
    context(_: LockContext)
    private suspend fun connectMember(user: User, connection: SocketId): Boolean {
        val player = players[user.sessionMemberId] ?: return false
        disconnectJobs.remove(player)?.cancel()
        if (player.connect(connection)) onChanged()
        return true
    }

    context(user: User)
    suspend fun disconnect(connection: SocketId) = updateLifecycle {
        if (closed) return@updateLifecycle
        val player = players[user.sessionMemberId] ?: return@updateLifecycle
        if (!player.disconnect(connection)) return@updateLifecycle
        state.onDisconnect(player)

        if (state is ServerSessionState.Lobby) {
            players.remove(user.sessionMemberId)
            disconnectJobs.remove(player)?.cancel()
            chat.removePlayer(player.id)

            if (noConnectedPlayers()) closeLocked() else onChanged()
            return@updateLifecycle
        }

        if (state is ServerSessionState.Finished && noConnectedPlayers()) {
            closeLocked()
            return@updateLifecycle
        }

        disconnectJobs[player] = scope.launch {
            delay(1.minutes)
            expireDisconnect(player, coroutineContext.job)
        }
        onChanged()
    }

    context(_: LockContext)
    private fun noConnectedPlayers() = players.values.none { it.connectionStatus == SessionPlayerConnectionStatus.Connected }

    private suspend fun expireDisconnect(disconnectedPlayer: ServerSessionPlayer, disconnectJob: Job) = updateLifecycle {
        if (closed || disconnectJobs[disconnectedPlayer] !== disconnectJob) return@updateLifecycle
        disconnectJobs.remove(disconnectedPlayer)
        disconnectedPlayer.expireDisconnect()

        (state as? ServerSessionState.InGame)?.expireIfNeeded()

        when (state) {
            is ServerSessionState.InGame if players.values.all { it.connectionStatus == SessionPlayerConnectionStatus.Disconnected } -> {
                finishWith(GameFinishReason.Abandoned, winner = null)
            }
            is ServerSessionState.Lobby if noConnectedPlayers() -> closeLocked()
            is ServerSessionState.Finished if noConnectedPlayers() -> closeLocked()
            else -> onChanged()
        }
    }

    private suspend fun <T> updateLifecycle(block: suspend context(LockContext) () -> T): T = withContext(NonCancellable) {
        try {
            lock.withLock { block() }
        } finally {
            // Service creation takes the service lock before the session lock; never invert that order.
            if (closed) service.removeSession(this@ServerSession)
        }
    }

    context(_: LockContext)
    private suspend fun closeLocked() {
        if (closed) return

        disconnectJobs.values.forEach { it.cancel() }
        disconnectJobs.clear()
        if (state is ServerSessionState.InGame) {
            finishWith(GameFinishReason.Terminated, winner = null)
            if (closed) return
        }

        this.state.stop()
        state = ServerSessionState.Closed(games.toList())
        onChanged()
    }

    suspend inline fun <reified S : ServerSessionState> withState(crossinline block: suspend context(LockContext) S.() -> Unit) = updateLifecycle {
        if (closed) throw InvalidSessionStateException()

        // Settle an elapsed clock under the same lock as the action, before selecting
        // its state. A delayed timeout job must not let a late move or surrender win.
        (state as? ServerSessionState.InGame)?.expireIfNeeded()
        val state = state as? S
            ?: throw InvalidSessionStateException()

        block(state)
    }

    context(user: User, _: LockContext)
    internal fun currentPlayer() = players[user.sessionMemberId]
        ?: throw InvalidSessionStateException()

    context(_: LockContext)
    internal fun getPlayer(predicate: (ServerSessionPlayer) -> Boolean) = players.values.single(predicate)

    context(user: User)
    suspend fun toDto(): SessionDto = lock.withLock {
        buildDto(players[user.sessionMemberId])
    }

    context(user: User)
    suspend fun toSummary(): SessionSummaryDto? = lock.withLock {
        val state = when (state) {
            is ServerSessionState.Lobby -> SessionStateTypeDto.Lobby
            is ServerSessionState.InGame -> SessionStateTypeDto.InGame
            is ServerSessionState.Finished -> SessionStateTypeDto.Finished
            is ServerSessionState.Closed -> return@withLock null
        }
        SessionSummaryDto(
            id = id,
            options = options,
            createdAt = createdAt,
            startedAt = startedAt,
            revision = revision,
            state = state,
            players = players.values.map { it.toDto(null).toSummary() },
            access = accessFor(players[user.sessionMemberId]),
        )
    }

    context(_: LockContext)
    private fun accessFor(viewer: ServerSessionPlayer?) = when {
        viewer != null -> SessionAccessDto.Joined(viewer.id)
        !closed && players.size < 2 -> SessionAccessDto.Joinable
        else -> SessionAccessDto.Spectator
    }

    context(_: LockContext)
    private suspend fun buildDto(viewer: ServerSessionPlayer?): SessionDto {
        val game = state as? ServerSessionState.GameServerSessionState
        return SessionDto(
            id = id,
            options = options,
            createdAt = createdAt,
            startedAt = startedAt,
            revision = revision,
            state = state.toDto(viewer),
            players = players.values.map { player ->
                val playerClock = game?.let { activeGame ->
                    activeGame.gameClock.playerTimeRemaining(player.color)?.let { remaining ->
                        if (activeGame is ServerSessionState.InGame && activeGame.position.nextTurn.player == player.color) {
                            PlayerClockDto.Running(remaining)
                        } else {
                            PlayerClockDto.Stopped(remaining)
                        }
                    }
                }

                player.toDto(playerClock)
            },
            game = game?.let { game ->
                GameStateDto(
                    id = game.id,
                    moves = game.position.moves.map { GameMoveDto(it.player.id, it.coordinate, it.timestamp) },
                )
            },
            chat = chat.snapshot,
            access = accessFor(viewer),
        )
    }

    context(_: LockContext)
    internal suspend fun onChanged() {
        withContext(NonCancellable) {
            revision += 1
            val spectator = buildDto(viewer = null)
            val playerViews = players.mapValues { (_, player) -> buildDto(player) }
            service.emitSessionUpdate(SessionUpdate.Update(id, spectator, playerViews))

            val summary = spectator.toSummary()
            if (options.visibility == GameVisibility.Public && summary.copy(revision = 0) != lastLobbySummary?.copy(revision = 0)) {
                lastLobbySummary = summary
                service.emitSessionUpdate(
                    SessionUpdate.LobbyUpdated(id, summary, playerViews.mapValues { (_, view) -> view.toSummary() }),
                )
            }
        }
    }

    context(_: LockContext)
    private suspend fun createProfile(user: User) = when (user) {
        is User.Anonymous -> ProfileSnapshot(
            reference = null,
            discordId = null,
            displayName = "Guest ${user.clientId.displayId}",
            avatarUrl = null,
        )
        is User.Authenticated -> {
            val profile = service.profileRepository.getProfile(user.profileId)
                .let {
                    check(it.isSuccess())
                    it.value
                }

            ProfileSnapshot(
                reference = ProfileReference(ProfileRepository.Empty, FinishedGameRepository.Empty, user.profileId),
                discordId = profile.discordId,
                displayName = profile.displayName,
                avatarUrl = profile.avatarUrl,
            )
        }
    }

    context(_: LockContext)
    private suspend fun createPlayer(user: User) = ServerSessionPlayer(
        id = PlayerId(NanoId.generate("P").value),
        color = CellOwner.entries.first { color -> players.values.none { it.color == color } },
        profile = createProfile(user),
    )
}

internal class ServerSessionPlayer(
    override val id: PlayerId,
    override val color: CellOwner,
    override val profile: ProfileSnapshot,
) : SessionPlayer {
    override val tournamentMatchWins = null
    override val elo = null

    private val connections = mutableSetOf<SocketId>()

    override var connectionStatus = SessionPlayerConnectionStatus.Disconnected
        private set

    @IgnorableReturnValue
    context(_: LockContext)
    fun connect(connection: SocketId): Boolean {
        connections += connection
        val changed = connectionStatus != SessionPlayerConnectionStatus.Connected
        connectionStatus = SessionPlayerConnectionStatus.Connected

        return changed
    }

    @IgnorableReturnValue
    context(_: LockContext)
    fun disconnect(connection: SocketId): Boolean {
        if (!connections.remove(connection) || connections.isNotEmpty()) return false

        connectionStatus = SessionPlayerConnectionStatus.Orphaned
        return true
    }

    context(_: LockContext)
    fun expireDisconnect() {
        check(connections.isEmpty())
        connectionStatus = SessionPlayerConnectionStatus.Disconnected
    }

    context(_: LockContext)
    fun toDto(clock: PlayerClockDto?) = SessionPlayerDto(
        id = id,
        profile = ProfileReferenceDto(
            id = profile.reference?.id,
            discordId = profile.discordId,
            displayName = profile.displayName,
            avatarUrl = profile.avatarUrl,
        ),
        connectionStatus = when (connectionStatus) {
            SessionPlayerConnectionStatus.Connected -> SessionPlayerConnectionStatusDto.Connected
            SessionPlayerConnectionStatus.Disconnected -> SessionPlayerConnectionStatusDto.Disconnected
            SessionPlayerConnectionStatus.Orphaned -> SessionPlayerConnectionStatusDto.Orphaned
        },
        clock = clock,
        color = color,
    )
}
