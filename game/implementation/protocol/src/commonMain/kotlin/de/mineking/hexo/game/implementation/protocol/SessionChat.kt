package de.mineking.hexo.game.implementation.protocol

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
data class SessionChatMessageDto(
    val id: SessionChatMessageId,
    val content: String,
    val timestamp: Instant,
    val authorId: SessionChatParticipantId,
)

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
