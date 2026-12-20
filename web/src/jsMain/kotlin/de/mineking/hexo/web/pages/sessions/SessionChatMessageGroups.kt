package de.mineking.hexo.web.pages.sessions

import de.mineking.hexo.game.model.session.SessionChatMessage
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal fun List<SessionChatMessage>.groupChatMessages(): List<List<SessionChatMessage>> {
    val groups = mutableListOf<MutableList<SessionChatMessage>>()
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
