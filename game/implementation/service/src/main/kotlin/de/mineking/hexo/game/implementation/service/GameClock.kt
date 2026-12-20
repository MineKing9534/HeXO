package de.mineking.hexo.game.implementation.service

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.model.TimeControl
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.time.TimeSource

internal class GameClock(
    private val control: TimeControl,
    initialPlayer: CellOwner,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val clock: Clock = Clock.System,
) {
    private val remainingByPlayer = when (control) {
        TimeControl.Unlimited -> mutableMapOf()
        is TimeControl.Turn -> CellOwner.entries.associateWith { control.turnTime }.toMutableMap()
        is TimeControl.Match -> CellOwner.entries.associateWith { control.mainTime }.toMutableMap()
    }

    private var activePlayer = initialPlayer
    private var turnStartedAt = timeSource.markNow()
    private var stopped = false

    var expiresAt: Instant? = remainingByPlayer[activePlayer]?.let { clock.now() + it }
        private set

    val hasExpired: Boolean get() = activePlayerTimeRemaining == Duration.ZERO

    val activePlayerTimeRemaining: Duration?
        get() = playerTimeRemaining(activePlayer)

    fun playerTimeRemaining(player: CellOwner): Duration? {
        val balance = remainingByPlayer[player] ?: return null
        if (stopped || player != activePlayer) return balance

        return (balance - turnStartedAt.elapsedNow()).coerceAtLeast(Duration.ZERO)
    }

    fun completeTurn(nextPlayer: CellOwner) {
        if (stopped) return

        if (control is TimeControl.Match) {
            remainingByPlayer[activePlayer] = checkNotNull(activePlayerTimeRemaining) + control.increment
        }

        activePlayer = nextPlayer
        if (control is TimeControl.Turn) {
            remainingByPlayer[nextPlayer] = control.turnTime
        }

        turnStartedAt = timeSource.markNow()
        expiresAt = remainingByPlayer[nextPlayer]?.let { clock.now() + it }
    }

    fun stop() {
        if (stopped) return

        activePlayerTimeRemaining?.let { remainingByPlayer[activePlayer] = it }

        stopped = true
        expiresAt = null
    }
}
