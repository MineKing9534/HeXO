package de.mineking.hexo.game.implementation.protocol.types

import de.mineking.hexo.game.model.game.PlayerId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration

@Serializable
sealed interface GameFinishReasonDto {
    @Serializable
    @SerialName("regular")
    data class Regular(val length: Int) : GameFinishReasonDto

    @Serializable
    @SerialName("timeout")
    data object Timeout : GameFinishReasonDto

    @Serializable
    @SerialName("surrender")
    data class Surrender(val surrenderingPlayerId: PlayerId) : GameFinishReasonDto

    @Serializable
    @SerialName("disconnect")
    data class Disconnect(val disconnectedPlayerId: PlayerId) : GameFinishReasonDto

    @Serializable
    @SerialName("draw")
    data object DrawAgreement : GameFinishReasonDto

    @Serializable
    @SerialName("terminated")
    data object Terminated : GameFinishReasonDto

    @Serializable
    @SerialName("abandoned")
    data object Abandoned : GameFinishReasonDto

    @Serializable
    @SerialName("aborted")
    data class Aborted(val abortingPlayerId: PlayerId) : GameFinishReasonDto
}

@Serializable
data class GameResultDto(
    val winnerId: PlayerId?,
    val duration: Duration,
    val reason: GameFinishReasonDto,
)
