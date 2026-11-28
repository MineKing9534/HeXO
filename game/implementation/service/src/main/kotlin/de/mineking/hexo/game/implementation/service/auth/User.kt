package de.mineking.hexo.game.implementation.service.auth

import de.mineking.hexo.game.model.profile.ProfileId
import kotlin.uuid.Uuid

@JvmInline
value class ClientId(val value: String) {
    companion object {
        fun generate() = ClientId(Uuid.random().toHexString())
    }

    val displayId get() = value.hashCode().toHexString().take(4).uppercase()
}

internal sealed interface User {
    val clientId: ClientId

    data class Anonymous(override val clientId: ClientId) : User
    data class Authenticated(override val clientId: ClientId, val profileId: ProfileId) : User
}
