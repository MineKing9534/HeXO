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

    fun urlOf(id: I) = "$url/${id.value}"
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
