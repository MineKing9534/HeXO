package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.session.DrawAgreementError
import de.mineking.hexo.game.model.session.JoinedGameSession
import de.mineking.hexo.game.model.session.JoinedSessionState
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChat
import de.mineking.hexo.game.model.session.SessionChatDrawOfferStatus
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.utils.types.isSuccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal sealed interface SessionChatTimelineItem {
    val key: String
    val timestamp: Instant

    data class TextGroup(val group: List<SessionChatMessage.Text>, val isYou: Boolean) : SessionChatTimelineItem {
        override val key = "messages:${group.first().id.value}"
        override val timestamp = group.first().timestamp
    }

    data class System(val message: SessionChatMessage.System) : SessionChatTimelineItem {
        override val key = when (val event = message.event) {
            is SessionChatSystemEvent.DrawOffer -> "system:${message.id.value}:${event.status}"
            is SessionChatSystemEvent.GameEnded -> "system:${message.id.value}"
        }
        override val timestamp = message.timestamp
    }
}

internal class SessionChatController {
    var draft by mutableStateOf("")
    var showSpectators by mutableStateOf(true)
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var resolvingDrawId by mutableStateOf<SessionChatMessageId?>(null)
    private var drawErrorId by mutableStateOf<SessionChatMessageId?>(null)
    private var drawError by mutableStateOf<String?>(null)

    private var chat by mutableStateOf<SessionChat?>(null)
    private var session by mutableStateOf<SessionSnapshot?>(null)
    private var viewerParticipantIds by mutableStateOf(emptySet<SessionChatParticipantId>())
    private var viewerPlayerId by mutableStateOf<PlayerId?>(null)
    private var readMessageIds by mutableStateOf(emptySet<SessionChatMessageId>())

    private val visibleMessages by derivedStateOf {
        chat?.messages.orEmpty().filter(::isVisible).sortedBy { it.timestamp }
    }
    val timelineItems by derivedStateOf {
        val items = mutableListOf<SessionChatTimelineItem>()
        var group = mutableListOf<SessionChatMessage.Text>()

        fun flushGroup() {
            group.groupChatMessages().forEach { textGroup ->
                items += SessionChatTimelineItem.TextGroup(textGroup, isYou(textGroup.first()))
            }
            group = mutableListOf()
        }

        visibleMessages.forEach { message ->
            when (message) {
                is SessionChatMessage.Text -> group += message
                is SessionChatMessage.System -> {
                    flushGroup()
                    items += SessionChatTimelineItem.System(message)
                }
            }
        }
        flushGroup()
        items
    }
    val isEmpty get() = timelineItems.isEmpty()
    val lastMessageId get() = visibleMessages.lastOrNull()?.id
    val unreadCount get() = visibleMessages.count { it.id !in readMessageIds && countsAsUnread(it) }
    val isReadOnly get() = chat !is MutableSessionChat
    val enabled get() = (chat as? MutableSessionChat)?.enabled == true
    val isValid get() = enabled && !sending && draft.isNotBlank() && draft.length <= SESSION_CHAT_MAX_MESSAGE_LENGTH

    fun update(
        chat: SessionChat?,
        viewerParticipantIds: Set<SessionChatParticipantId>,
        session: SessionSnapshot,
        viewerPlayerId: PlayerId?,
    ) {
        this.chat = chat
        this.viewerParticipantIds = viewerParticipantIds
        this.viewerPlayerId = viewerPlayerId
        this.session = session
    }

    private fun countsAsUnread(message: SessionChatMessage): Boolean = when (message) {
        is SessionChatMessage.Text -> !isYou(message)
        is SessionChatMessage.System -> when (message.event) {
            is SessionChatSystemEvent.DrawOffer -> !isYou(message)
            is SessionChatSystemEvent.GameEnded -> false
        }
    }

    fun isYou(message: SessionChatMessage): Boolean = when (message) {
        is SessionChatMessage.Text -> message.author.id in viewerParticipantIds
        is SessionChatMessage.System -> when (val event = message.event) {
            is SessionChatSystemEvent.DrawOffer -> event.offeringPlayer.id == viewerPlayerId
            is SessionChatSystemEvent.GameEnded -> false
        }
    }

    fun canRespondToDraw(message: SessionChatMessage.System): Boolean {
        val offer = message.event as? SessionChatSystemEvent.DrawOffer ?: return false
        val joined = session as? JoinedGameSession ?: return false
        val state = joined.state as? JoinedSessionState.Game.InGame ?: return false
        val activeOffer = state.drawOffer ?: return false
        return offer.status == SessionChatDrawOfferStatus.Pending &&
            activeOffer.offeringPlayer.id == offer.offeringPlayer.id &&
            activeOffer.timestamp == message.timestamp && joined.self.id != offer.offeringPlayer.id
    }

    fun isResolvingDraw(message: SessionChatMessage.System) = resolvingDrawId == message.id

    fun drawError(message: SessionChatMessage.System) = drawError.takeIf { drawErrorId == message.id }

    suspend fun respondToDraw(message: SessionChatMessage.System, accept: Boolean) {
        if (!canRespondToDraw(message) || resolvingDrawId != null) return
        val state = (session as? JoinedGameSession)?.state as? JoinedSessionState.Game.InGame ?: return
        resolvingDrawId = message.id
        drawErrorId = message.id
        drawError = null
        try {
            val result = if (accept) state.requestDraw() else state.declineDraw()
            if (!result.isSuccess()) {
                drawError = when (result.error) {
                    DrawAgreementError.AlreadyOffered -> "You already offered a draw."
                    DrawAgreementError.NoDrawOffer -> "This draw offer is no longer available."
                    DrawAgreementError.Cooldown -> "You must wait before offering another draw."
                    DrawAgreementError.NotOpponent -> "Only the other player can respond to this offer."
                }
            }
        } catch (_: Throwable) {
            currentCoroutineContext().ensureActive()
            drawError = "Could not respond to the draw offer. Please try again."
        } finally {
            resolvingDrawId = null
        }
    }

    fun markRead() {
        readMessageIds = chat?.messages.orEmpty()
            .filter { it.id in readMessageIds || isVisible(it) }
            .mapTo(mutableSetOf()) { it.id }
    }

    private fun isVisible(message: SessionChatMessage): Boolean = when (message) {
        is SessionChatMessage.Text -> showSpectators || message.author.type !is SessionChatParticipantType.Spectator
        is SessionChatMessage.System -> true
    }

    suspend fun send() {
        val currentChat = chat as? MutableSessionChat ?: return
        if (!isValid) return
        val content = draft
        draft = ""
        sending = true
        error = null
        try {
            if (!currentChat.sendMessage(content).isSuccess()) {
                if (draft.isEmpty()) draft = content
                error = "Message was not sent. Please try again."
            }
        } catch (_: Throwable) {
            currentCoroutineContext().ensureActive()
            error = "Message could not be confirmed. Check chat before trying again."
        } finally {
            sending = false
        }
    }
}

private fun List<SessionChatMessage.Text>.groupChatMessages(): List<List<SessionChatMessage.Text>> {
    val groups = mutableListOf<MutableList<SessionChatMessage.Text>>()
    for (message in this) {
        val previous = groups.lastOrNull()?.last()
        val continuesGroup = previous != null &&
            previous.author.id == message.author.id &&
            (message.timestamp - previous.timestamp) in Duration.ZERO..1.minutes

        if (continuesGroup) {
            groups.last().add(message)
        } else {
            groups.add(mutableListOf(message))
        }
    }
    return groups
}
