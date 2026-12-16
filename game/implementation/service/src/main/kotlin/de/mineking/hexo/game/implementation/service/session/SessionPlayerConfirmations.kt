package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.utils.coroutines.LockContext
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

internal class SessionPlayerConfirmations(
    private val session: ServerSession,
    private val state: ServerSessionState,
    private val scope: CoroutineScope,
) {
    private val confirmations = mutableMapOf<ServerSessionPlayer, Job>()
    val players get() = confirmations.keys.toList()

    context(_: User, _: LockContext)
    suspend fun confirm(): Result<Unit, Nothing> {
        val player = session.currentPlayer()
        if (player.connectionStatus != SessionPlayerConnectionStatus.Connected) throw InvalidSessionStateException()
        if (player in confirmations) return Result.Success(Unit)

        confirmations[player] = scope.launch {
            delay(30.seconds)
            val expiryJob = coroutineContext.job
            return@launch with(state) {
                session.withUnchangedState {
                    if (confirmations[player] === expiryJob) {
                        confirmations.remove(player)
                        session.onChanged()
                    }
                }
            } ?: Unit
        }
        if (confirmations.size == 2) session.startNewGame()
        session.onChanged()
        return Result.Success(Unit)
    }

    context(_: LockContext)
    fun reset(player: ServerSessionPlayer) {
        confirmations.remove(player)?.cancel()
    }

    context(_: LockContext)
    fun clear() {
        confirmations.values.forEach { it.cancel() }
        confirmations.clear()
    }
}
