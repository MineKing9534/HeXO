package de.mineking.hexo.watchparty.model

import de.mineking.hexo.utils.types.EntityId
import de.mineking.hexo.utils.types.IError
import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
@Serializable
value class WatchPartyId(override val value: String) : EntityId {
    val code get() = value.removePrefix(PREFIX)

    companion object {
        const val PREFIX = "w"
        const val CODE_LENGTH = 6

        fun fromCode(code: String) = WatchPartyId(PREFIX + code)
    }
}

@JvmInline
@Serializable
value class WatchPartyConnectionId(val value: String) {
    companion object {
        fun generate() = WatchPartyConnectionId(Uuid.random().toString())
    }
}

@Serializable
data object WatchPartyNotFoundError : IError
