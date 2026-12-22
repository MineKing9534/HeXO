package de.mineking.hexo.game.implementation.client.game

import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.game.PlayerId

internal fun GameResultDto.toModel(getPlayerById: (PlayerId) -> Player) = GameResult(
    winner = winnerId?.let(getPlayerById),
    duration = duration,
    reason = when (val reason = reason) {
        is GameFinishReasonDto.Regular -> GameFinishReason.Regular(reason.length)
        is GameFinishReasonDto.Timeout -> GameFinishReason.Timeout
        is GameFinishReasonDto.Surrender -> GameFinishReason.Surrender(getPlayerById(reason.surrenderingPlayerId))
        is GameFinishReasonDto.Disconnect -> GameFinishReason.Disconnect(getPlayerById(reason.disconnectedPlayerId))
        is GameFinishReasonDto.DrawAgreement -> GameFinishReason.DrawAgreement
        is GameFinishReasonDto.Terminated -> GameFinishReason.Terminated
        is GameFinishReasonDto.Abandoned -> GameFinishReason.Abandoned
        is GameFinishReasonDto.Aborted -> GameFinishReason.Aborted(getPlayerById(reason.abortingPlayerId))
    },
)
