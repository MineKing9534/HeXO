package de.mineking.hexo.web.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.DEFAULT_MOVES_PER_TURN
import de.mineking.hexo.board.take
import de.mineking.hexo.game.model.PlayerClock
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FinishedGameWithPosition
import de.mineking.hexo.game.model.game.GameWithPosition
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.web.audio.SoundEffect
import de.mineking.hexo.web.rememberSoundPlayer
import de.mineking.hexo.web.settings.SettingsKey
import de.mineking.hexo.web.settings.collectAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun rememberPlayerClock(game: GameWithPosition, move: Int, player: Player): PlayerClock? {
    if (game !is FinishedGameWithPosition) return (player as? GameSessionPlayer)?.clock

    val selectedMove = move.coerceIn(0, game.moveCount)
    val clocks = remember(game, selectedMove) {
        reconstructPlayerTimes(game, selectedMove).mapValues { PlayerClock.Stopped(it.value) }
    }
    return clocks[player.color]
}

@Composable
internal fun PlayerClock.rememberRemainingTime(): Duration {
    if (this is PlayerClock.Stopped) return remaining.coerceAtLeast(Duration.ZERO)

    var remaining by remember(this) { mutableStateOf(this.remaining) }
    LaunchedEffect(this) {
        while (isActive) {
            remaining = this@rememberRemainingTime.remaining
            delay(100.milliseconds)
        }
    }
    CountdownWarning(remaining)
    return remaining
}

@Composable
private fun CountdownWarning(remaining: Duration) {
    val soundPlayer = rememberSoundPlayer()
    val enabled by SettingsKey.SessionViewTimerSounds.collectAsState()

    LaunchedEffect(remaining.inWholeSeconds) {
        if (enabled && remaining > Duration.ZERO && remaining <= 10.seconds) {
            soundPlayer.play(SoundEffect.CountdownWarning)
        }
    }
}

private fun reconstructPlayerTimes(game: FinishedGameWithPosition, move: Int): Map<CellOwner, Duration> {
    val control = game.options.timeControl
    val initialTime = when (control) {
        TimeControl.Unlimited -> return emptyMap()
        is TimeControl.Turn -> control.turnTime
        is TimeControl.Match -> control.mainTime
    }
    val remaining = CellOwner.entries.associateWith { initialTime }.toMutableMap()
    var turnStartedAt = game.startedAt

    for (turn in game.position.take(move).turns) {
        val lastMove = turn.moves.last()
        val elapsed = (lastMove.timestamp - turnStartedAt).coerceAtLeast(Duration.ZERO)
        val playerTime = (remaining.getValue(turn.meta.player) - elapsed).coerceAtLeast(Duration.ZERO)
        remaining[turn.meta.player] = if (turn.moves.size == DEFAULT_MOVES_PER_TURN) control.afterCompletedTurn(playerTime) else playerTime

        turnStartedAt = lastMove.timestamp
    }

    // Account for time after the last placement, such as waiting for a timeout or surrender.
    if (move == game.moveCount) {
        val finishedAt = game.startedAt + game.result.duration
        val elapsed = (finishedAt - turnStartedAt).coerceAtLeast(Duration.ZERO)
        val currentPlayer = game.position.nextTurn.player
        remaining[currentPlayer] = (remaining.getValue(currentPlayer) - elapsed).coerceAtLeast(Duration.ZERO)
    }
    return remaining
}

private fun TimeControl.afterCompletedTurn(remaining: Duration): Duration = when (this) {
    TimeControl.Unlimited -> remaining
    is TimeControl.Turn -> turnTime
    is TimeControl.Match -> remaining + increment
}
