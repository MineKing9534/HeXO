package de.mineking.hexo.game.implementation.service

import de.mineking.hexo.database.DatabaseManager
import de.mineking.hexo.game.implementation.service.auth.AuthSessionManager
import de.mineking.hexo.game.implementation.service.auth.authRoutes
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.game.gameRoutes
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.implementation.service.profile.profileRoutes
import de.mineking.hexo.game.implementation.service.session.SessionService
import de.mineking.hexo.game.implementation.service.session.sessionRoutes
import de.mineking.hexo.server.api.ApiModule
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import io.ktor.util.AttributeKey

internal val moduleKey = AttributeKey<GameApiModule>("module")

class GameApiModule(
    database: DatabaseManager,
    internal val authSessionManager: AuthSessionManager,
) : ApiModule() {
    private val profileRepository = ProfileRepository(database)
    private val gameRepository = GameRepository(database)

    override fun Route.registerRoutes() {
        install(createRouteScopedPlugin("GameApiModulePlugin") {
            onCall {
                it.attributes[moduleKey] = this@GameApiModule
            }
        })

        val sessionService = SessionService(profileRepository, gameRepository, application)

        authRoutes(authSessionManager)
        profileRoutes(profileRepository, gameRepository)
        gameRoutes(gameRepository)
        sessionRoutes(sessionService)
    }
}
