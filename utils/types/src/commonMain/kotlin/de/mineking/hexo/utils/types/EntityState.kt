package de.mineking.hexo.utils.types

interface EntityId {
    val value: String
}

interface Entity<I : EntityId> {
    val id: I
    val url: String
}

interface EntityRepository<@Suppress("unused") out T : Entity<I>, I : EntityId> {
    val url: String

    fun urlOf(id: I) = "$url/${id.value.encodeUrlPathSegment()}"
}

private fun String.encodeUrlPathSegment(): String = buildString {
    val hex = "0123456789ABCDEF"
    for (byte in this@encodeUrlPathSegment.encodeToByteArray()) {
        val value = byte.toInt() and 0xFF
        val char = value.toChar()
        if (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char in "-._~") {
            append(char)
        } else {
            append('%')
            append(hex[value ushr 4])
            append(hex[value and 0x0F])
        }
    }
}

sealed interface EntityState<out T, out E : IError> {
    data object Loading : EntityState<Nothing, Nothing>
    data class Data<out T>(val value: T) : EntityState<T, Nothing>
    data class Error<out E : IError>(val error: E) : EntityState<Nothing, E>
    data class Failed(val exception: Throwable) : EntityState<Nothing, Nothing>
}

inline fun <T, E : IError, F : IError> EntityState<T, E>.mapError(mapper: (E) -> F): EntityState<T, F> = when (this) {
    is EntityState.Data -> EntityState.Data(value)
    is EntityState.Error -> EntityState.Error(mapper(error))
    is EntityState.Failed -> EntityState.Failed(exception)
    is EntityState.Loading -> EntityState.Loading
}

class EntityNotFoundException(override val message: String? = null) : RuntimeException()
