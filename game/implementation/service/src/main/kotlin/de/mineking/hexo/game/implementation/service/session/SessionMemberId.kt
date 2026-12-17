package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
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
