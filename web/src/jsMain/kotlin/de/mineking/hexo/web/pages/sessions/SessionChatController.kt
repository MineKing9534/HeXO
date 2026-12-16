package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChat
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatParticipantId
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.utils.types.isSuccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class SessionChatController {
    var draft by mutableStateOf("")
    var showSpectators by mutableStateOf(true)
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var chat by mutableStateOf<SessionChat?>(null)
    private var viewerParticipantIds by mutableStateOf(emptySet<SessionChatParticipantId>())
    private var readMessageIds by mutableStateOf(emptySet<SessionChatMessageId>())

    private val messages by derivedStateOf { chat?.messages.orEmpty().filter(::isVisible) }
    val isEmpty get() = messages.isEmpty()
    val lastMessageId get() = messages.lastOrNull()?.id
    val messageGroups by derivedStateOf { messages.groupChatMessages() }
    val unreadCount get() = messages.count { it.id !in readMessageIds && !isYou(it) }
    val isReadOnly get() = chat !is MutableSessionChat
    val enabled get() = (chat as? MutableSessionChat)?.enabled == true
    val isValid get() = enabled && !sending && draft.isNotBlank() && draft.length <= SESSION_CHAT_MAX_MESSAGE_LENGTH

    fun update(chat: SessionChat?, viewerParticipantIds: Set<SessionChatParticipantId>) {
        this.chat = chat
        this.viewerParticipantIds = viewerParticipantIds
    }

    fun isYou(message: SessionChatMessage): Boolean = message.author.id in viewerParticipantIds

    fun markRead() {
        readMessageIds = chat?.messages.orEmpty().filter { it.id in readMessageIds || isVisible(it) }.mapTo(mutableSetOf()) { it.id }
    }

    private fun isVisible(message: SessionChatMessage): Boolean =
        showSpectators || message.author.type !is SessionChatParticipantType.Spectator

    suspend fun send() {
        val currentChat = chat as? MutableSessionChat ?: return
        if (!isValid) return
        val content = draft
        sending = true
        error = null
        try {
            if (currentChat.sendMessage(content).isSuccess()) {
                if (draft == content) draft = ""
            } else {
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
