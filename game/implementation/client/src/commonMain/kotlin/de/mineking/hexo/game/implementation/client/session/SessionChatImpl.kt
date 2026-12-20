package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketChatMessageRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.profile.ProfileReference
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatParticipant
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayer
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.types.Result

internal class SessionChatImpl(
    dto: SessionChatDto,
    profileRepository: ProfileRepository,
    override val enabled: Boolean,
    players: List<SessionPlayer>,
    private val sessionId: SessionId,
    private val socket: AbstractSocketIOClient<*, SessionSocketRequest>,
) : MutableSessionChat {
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
        object : SessionChatMessage {
            override val id = message.id
            override val content = message.content
            override val timestamp = message.timestamp
            override val author = checkNotNull(participants[message.authorId]) { "Unknown chat author: ${message.authorId}" }
        }
    }

    override suspend fun sendMessage(content: String): Result<Unit, CannotSendMessageError> {
        if (!enabled || !socket.connected.value || content.isBlank() || content.length > SESSION_CHAT_MAX_MESSAGE_LENGTH) {
            return Result.Error(CannotSendMessageError)
        }

        return socket.requestAwait(SessionSocketChatMessageRequest(sessionId, content))
    }
}
