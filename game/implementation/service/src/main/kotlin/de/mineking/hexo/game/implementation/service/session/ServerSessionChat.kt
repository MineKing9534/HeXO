package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.database.NanoId
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionChatMessageDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.utils.coroutines.LockContext
import de.mineking.hexo.utils.types.Result
import kotlin.time.Clock

private const val SESSION_CHAT_HISTORY_LIMIT = 100

internal class ServerSessionChat(private val clock: Clock) {
    private val history = ArrayDeque<SessionChatMessageDto>()
    private val participants = mutableMapOf<SessionMemberId, SessionChatParticipantDto>()

    val snapshot get() = SessionChatDto(history.toList(), participants.values.toList())

    context(_: LockContext)
    fun send(
        member: SessionMemberId,
        content: String,
        type: SessionChatParticipantTypeDto,
        profile: ProfileSnapshot,
    ): Result<Unit, CannotSendMessageError> {
        val text = content.trim()
        if (text.isEmpty() || content.length > SESSION_CHAT_MAX_MESSAGE_LENGTH) return Result.Error(CannotSendMessageError)

        val author = SessionChatParticipantDto(
            id = participants[member]?.id ?: SessionChatParticipantId(NanoId.generate().value),
            type = type,
            profile = ProfileReferenceDto(profile.reference?.id, profile.discordId, profile.displayName, profile.avatarUrl),
        )
        participants[member] = author
        history.addLast(SessionChatMessageDto(SessionChatMessageId(NanoId.generate().value), text, clock.now(), author.id))
        if (history.size > SESSION_CHAT_HISTORY_LIMIT) {
            val expiredAuthor = history.removeFirst().authorId
            if (history.none { it.authorId == expiredAuthor }) participants.values.removeAll { it.id == expiredAuthor }
        }
        return Result.Success(Unit)
    }
}
