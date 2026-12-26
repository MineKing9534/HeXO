package de.mineking.hexo.game.implementation.service.profile

import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.auth.user
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.game.toFinishedGameSelector
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileIdentifier
import de.mineking.hexo.utils.types.flatMap
import de.mineking.hexo.utils.types.isSuccess
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail

internal fun Route.profileRoutes(profileRepository: ProfileRepository, gameRepository: GameRepository) {
    route("profiles") {
        get {
            val name = call.queryParameters.getOrFail("name")
            if (name.isBlank()) throw BadRequestException("'name' must not be blank!")

            val result = profileRepository.searchProfiles(name)

            call.respond(result)
        }

        fun Route.profileRoutes(identifier: suspend ApplicationCall.(String) -> ProfileIdentifier) {
            route("{id}") {
                get {
                    val id = call.parameters.getOrFail("id")
                    val result = profileRepository.getProfile(call.identifier(id))

                    call.respond(
                        status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.NotFound,
                        message = result,
                    )
                }

                get("games") {
                    val id = call.parameters.getOrFail("id")
                    val selector = call.queryParameters.toFinishedGameSelector()
                    val result = profileRepository.getProfile(call.identifier(id))
                        .flatMap { gameRepository.getProfileHistory(it.id, selector) }

                    call.respond(
                        status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.NotFound,
                        message = result,
                    )
                }

                get("statistics") {
                    val id = call.parameters.getOrFail("id")
                    val result = profileRepository.getProfileStatistics(call.identifier(id))

                    call.respond(
                        status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.NotFound,
                        message = result,
                    )
                }
            }
        }

        profileRoutes {
            if (it == "@me") {
                val user = user<User.Authenticated>()
                return@profileRoutes user.profileId
            }

            ProfileId(it)
        }

        route("by-name") {
            profileRoutes { ProfileIdentifier.Name(it) }
        }

        route("by-discord") {
            profileRoutes { ProfileIdentifier.Discord(DiscordUserId(it.toLong())) }
        }
    }
}
