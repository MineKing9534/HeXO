package de.mineking.hexo.game.implementation.protocol

import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.game.model.session.SessionId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
data class SessionChatDto(
    val messages: List<SessionChatMessageDto> = emptyList(),
    val participants: List<SessionChatParticipantDto> = emptyList(),
)

@Serializable
sealed interface SessionChatMessageDto {
    val id: SessionChatMessageId
    val timestamp: Instant

    @Serializable
    @SerialName("text")
    data class Text(
        override val id: SessionChatMessageId,
        val content: String,
        override val timestamp: Instant,
        val authorId: SessionChatParticipantId,
    ) : SessionChatMessageDto

    @Serializable
    @SerialName("system")
    data class System(
        override val id: SessionChatMessageId,
        override val timestamp: Instant,
        val event: SessionChatSystemEventDto,
    ) : SessionChatMessageDto
}

@Serializable
sealed interface SessionChatSystemEventDto {
    @Serializable
    @SerialName("draw-offer")
    data class DrawOffer(
        val offeringPlayerId: PlayerId,
        val status: SessionChatDrawOfferStatusDto,
    ) : SessionChatSystemEventDto

    @Serializable
    @SerialName("game-ended")
    data class GameEnded(val result: GameResultDto) : SessionChatSystemEventDto
}

@Serializable
enum class SessionChatDrawOfferStatusDto {
    @SerialName("pending") Pending,
    @SerialName("accepted") Accepted,
    @SerialName("declined") Declined,
    @SerialName("cancelled") Cancelled,
    @SerialName("ended") Ended,
}

@Serializable
data class SessionChatParticipantDto(
    val id: SessionChatParticipantId,
    val type: SessionChatParticipantTypeDto,
    val profile: ProfileReferenceDto,
)

@Serializable
sealed interface SessionChatParticipantTypeDto {
    @Serializable
    @SerialName("player")
    data class Player(val playerId: PlayerId) : SessionChatParticipantTypeDto

    @Serializable
    @SerialName("spectator")
    data object Spectator : SessionChatParticipantTypeDto
}

@Serializable
@SerialName("chat-message")
data class SessionSocketChatMessageRequest(val id: SessionId, val content: String) : SessionSocketRequest
