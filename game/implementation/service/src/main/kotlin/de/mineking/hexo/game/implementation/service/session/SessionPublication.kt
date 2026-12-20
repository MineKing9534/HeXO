package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId

internal sealed interface SessionMemberId {
    data class Anonymous(val clientId: ClientId) : SessionMemberId
    data class Authenticated(val profileId: ProfileId) : SessionMemberId
}

internal val User.sessionMemberId: SessionMemberId
    get() = when (this) {
        is User.Anonymous -> SessionMemberId.Anonymous(clientId)
        is User.Authenticated -> SessionMemberId.Authenticated(profileId)
    }

/** An immutable revision shared by HTTP responses, acknowledgements and socket updates. */
internal class SessionPublication(
    private val data: SessionDto,
    private val audience: SessionAudience,
    previous: SessionPublication? = null,
) {
    val id = data.id
    private val summary = data.toSummary()
    val visibility get() = audience.visibility

    val lobbyChanged = previous == null || summary.copy(revision = 0) != previous.summary.copy(revision = 0) || audience != previous.audience

    fun forUser(user: User) = data.copy(access = audience.accessFor(user))
    fun summaryForUser(user: User) = summary.copy(access = audience.accessFor(user))
}

context(user: User)
internal suspend fun ServerSession.toDto() = publication().forUser(user)

internal data class SessionAudience(
    val members: Map<SessionMemberId, PlayerId>,
    val canJoin: Boolean,
    val visibility: GameVisibility,
) {
    fun accessFor(user: User): SessionAccessDto {
        val playerId = members[user.sessionMemberId]
        return when {
            playerId != null -> SessionAccessDto.Joined(playerId)
            canJoin -> SessionAccessDto.Joinable
            else -> SessionAccessDto.Spectator
        }
    }
}
