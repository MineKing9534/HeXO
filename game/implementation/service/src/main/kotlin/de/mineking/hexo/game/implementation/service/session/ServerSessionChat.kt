package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.database.NanoId
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDrawOfferStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionChatMessageDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionChatSystemEventDto
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.CannotSendMessageError
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.utils.coroutines.LockContext
import de.mineking.hexo.utils.types.Result
import kotlin.time.Clock
import kotlin.time.Instant

private const val SESSION_CHAT_HISTORY_LIMIT = 100

internal class ServerSessionChat(private val clock: Clock) {
    private val history = ArrayDeque<SessionChatMessageDto>()
    private val participants = mutableMapOf<SessionMemberId, SessionChatParticipantDto>()

    val snapshot get() = SessionChatDto(history.toList(), participants.values.toList())

    context(_: LockContext)
    fun addDrawOffer(playerId: PlayerId, timestamp: Instant): SessionChatMessageId {
        val id = SessionChatMessageId(NanoId.generate("m").value)
        append(SessionChatMessageDto.System(id, timestamp, SessionChatSystemEventDto.DrawOffer(playerId, SessionChatDrawOfferStatusDto.Pending)))
        return id
    }

    context(_: LockContext)
    fun resolveDrawOffer(id: SessionChatMessageId, status: SessionChatDrawOfferStatusDto) {
        val index = history.indexOfFirst { it.id == id }
        val message = history.getOrNull(index) as? SessionChatMessageDto.System ?: return
        val offer = message.event as? SessionChatSystemEventDto.DrawOffer ?: return
        history[index] = message.copy(event = offer.copy(status = status))
    }

    context(_: LockContext)
    fun addGameEnded(game: FinishedGameSnapshotDto, timestamp: Instant) {
        val id = SessionChatMessageId(NanoId.generate("m").value)
        append(SessionChatMessageDto.System(id, timestamp, SessionChatSystemEventDto.GameEnded(game)))
    }

    context(_: LockContext)
    private fun append(message: SessionChatMessageDto) {
        history.addLast(message)
        if (history.size <= SESSION_CHAT_HISTORY_LIMIT) return

        val expiredAuthor = (history.removeFirst() as? SessionChatMessageDto.Text)?.authorId ?: return
        if (history.none { it is SessionChatMessageDto.Text && it.authorId == expiredAuthor }) {
            participants.values.removeAll { it.id == expiredAuthor }
        }
    }

    context(_: LockContext)
    fun removePlayer(playerId: PlayerId) {
        participants.replaceAll { _, participant ->
            if (participant.type == SessionChatParticipantTypeDto.Player(playerId)) {
                participant.copy(type = SessionChatParticipantTypeDto.Spectator)
            } else {
                participant
            }
        }
    }

    context(_: LockContext)
    fun send(
        member: SessionMemberId,
        content: String,
        type: SessionChatParticipantTypeDto,
        profile: ProfileSnapshot,
    ): Result<Unit, CannotSendMessageError> = add(member, content.trim(), type, profile)

    context(_: LockContext)
    private fun add(
        member: SessionMemberId,
        text: String,
        type: SessionChatParticipantTypeDto,
        profile: ProfileSnapshot,
    ): Result<Unit, CannotSendMessageError> {
        if (text.isEmpty() || text.length > SESSION_CHAT_MAX_MESSAGE_LENGTH) return Result.Error(CannotSendMessageError)

        val author = SessionChatParticipantDto(
            id = participants[member]?.id ?: SessionChatParticipantId(NanoId.generate("c").value),
            type = type,
            profile = ProfileReferenceDto(profile.reference?.id, profile.discordId, profile.displayName, profile.avatarUrl),
        )
        participants[member] = author
        append(SessionChatMessageDto.Text(SessionChatMessageId(NanoId.generate("m").value), text, clock.now(), author.id))
        return Result.Success(Unit)
    }
}
