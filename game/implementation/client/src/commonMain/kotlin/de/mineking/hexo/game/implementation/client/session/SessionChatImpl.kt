package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.client.game.toModel
import de.mineking.hexo.game.implementation.protocol.SessionChatDrawOfferStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionChatMessageDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionChatSystemEventDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketChatMessageRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.GameSessionPlayer
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChatDrawOfferStatus
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatParticipant
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.types.Result

internal class SessionChatImpl(
    dto: SessionChatDto,
    profileRepository: ProfileRepository,
    override val enabled: Boolean,
    private val players: List<SessionPlayer>,
    private val sessionId: SessionId,
    private val socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : MutableSessionChat {
    private fun getPlayerById(id: PlayerId) = players.firstOrNull { it.id == id } as? GameSessionPlayer
        ?: throw MissingSessionPlayerException()

    private val participants = dto.participants.associate { participant ->
        participant.id to object : SessionChatParticipant {
            override val id = participant.id

            override val type = when (val type = participant.type) {
                is SessionChatParticipantTypeDto.Player -> SessionChatParticipantType.Player(
                    players.firstOrNull { it.id == type.playerId } ?: throw MissingSessionPlayerException(),
                )
                SessionChatParticipantTypeDto.Spectator -> SessionChatParticipantType.Spectator
            }

            override val profile = participant.profile.let { profile ->
                ProfileSnapshot(
                    reference = profile.id?.let { ProfileReference(profileRepository, FinishedGameRepository.Empty, it) },
                    discordId = profile.discordId,
                    displayName = profile.displayName,
                    avatarUrl = profile.avatarUrl,
                )
            }
        }
    }

    override val messages = dto.messages.map { message ->
        when (message) {
            is SessionChatMessageDto.Text -> SessionChatMessage.Text(
                id = message.id,
                timestamp = message.timestamp,
                content = message.content,
                author = checkNotNull(participants[message.authorId]) { "Unknown chat author: ${message.authorId}" },
            )
            is SessionChatMessageDto.System -> SessionChatMessage.System(
                id = message.id,
                timestamp = message.timestamp,
                event = when (val event = message.event) {
                    is SessionChatSystemEventDto.DrawOffer -> SessionChatSystemEvent.DrawOffer(
                        offeringPlayer = getPlayerById(event.offeringPlayerId),
                        status = event.status.toModel(),
                    )
                    is SessionChatSystemEventDto.GameEnded -> SessionChatSystemEvent.GameEnded(
                        result = event.result.toModel(::getPlayerById),
                    )
                },
            )
        }
    }

    override suspend fun sendMessage(content: String): Result<Unit, CannotSendMessageError> {
        if (!enabled || !socket.connected.value || content.isBlank() || content.length > SESSION_CHAT_MAX_MESSAGE_LENGTH) {
            return Result.Error(CannotSendMessageError)
        }

        return socket.requestAwait(SessionSocketChatMessageRequest(sessionId, content))
    }
}

private fun SessionChatDrawOfferStatusDto.toModel() = when (this) {
    SessionChatDrawOfferStatusDto.Pending -> SessionChatDrawOfferStatus.Pending
    SessionChatDrawOfferStatusDto.Accepted -> SessionChatDrawOfferStatus.Accepted
    SessionChatDrawOfferStatusDto.Declined -> SessionChatDrawOfferStatus.Declined
    SessionChatDrawOfferStatusDto.Cancelled -> SessionChatDrawOfferStatus.Cancelled
    SessionChatDrawOfferStatusDto.Ended -> SessionChatDrawOfferStatus.Ended
}
