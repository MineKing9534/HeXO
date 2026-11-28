package de.mineking.hexo.game.model

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

sealed interface TimeControl {
    data object Unlimited : TimeControl

    data class Turn(
        val turnTime: Duration,
    ) : TimeControl

    data class Match(
        val mainTime: Duration,
        val increment: Duration,
    ) : TimeControl
}

sealed interface PlayerClock {
    val remaining: Duration

    data class Stopped(override val remaining: Duration) : PlayerClock
    data class Running(val expiresAt: Instant) : PlayerClock {
        override val remaining get() = (expiresAt - Clock.System.now()).coerceAtLeast(Duration.ZERO)
    }
}
