package de.mineking.hexo.game.implementation.service.game

import de.mineking.hexo.game.model.game.FinishedGameSelector
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.rated
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.offset
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail

internal fun Route.gameRoutes(repository: GameRepository) {
    route("games") {
        get {
            call.respond(repository.getGlobalHistory(call.queryParameters.toFinishedGameSelector()))
        }

        get("{id}") {
            val id = GameId(call.parameters.getOrFail("id"))
            val result = repository.getGame(id)

            call.respond(
                status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.NotFound,
                message = result,
            )
        }
    }
}

internal fun Parameters.toFinishedGameSelector(): FinishedGameSelector {
    fun integer(name: String, default: Int? = null): Int = this[name]?.let {
        it.toIntOrNull() ?: throw BadRequestException("Invalid $name '$it'")
    } ?: default ?: throw BadRequestException("$name is required")

    val offset = integer("offset", 0)
    val limit = integer("limit")
    if (offset < 0) throw BadRequestException("offset must not be negative")
    if (limit !in 1..MAX_GAME_HISTORY_PAGE_SIZE) {
        throw BadRequestException("limit must be between 1 and $MAX_GAME_HISTORY_PAGE_SIZE")
    }
    val rated = when (val value = this["rated"]) {
        null, "all" -> null
        "rated" -> true
        "unrated" -> false
        else -> throw BadRequestException("Invalid rated filter '$value'")
    }

    return FinishedGameSelector.offset(offset).limit(limit).rated(rated)
}
