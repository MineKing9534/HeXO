package de.mineking.hexo.launcher.web

import de.mineking.discord.extensions.installDiscordToolKit
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.hexo.discord.emojis.registerEmojis
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.model.plus
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.HdsHttpClient
import de.mineking.hexo.launcher.loadConfig
import de.mineking.hexo.launcher.web.routes.embedThumbnailRoutes
import de.mineking.hexo.launcher.web.routes.gameRoutes
import de.mineking.hexo.launcher.web.routes.profilesRoute
import de.mineking.hexo.launcher.web.routes.sandboxRoute
import de.mineking.hexo.launcher.web.routes.sessionRoutes
import de.mineking.hexo.launcher.web.routes.watchPartyRoutes
import de.mineking.hexo.launcher.web.web.BuildConfig
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.path
import io.ktor.server.routing.IgnoreTrailingSlash
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import net.dv8tion.jda.api.JDABuilder
import kotlin.coroutines.EmptyCoroutineContext

suspend fun main() {
    val config = loadConfig<WebApplicationConfig>()
    val jda = JDABuilder.createLight(config.bot.token).build()

    try {
        jda.awaitReady()

        val dtk = installDiscordToolKit(jda, CoroutineScope(EmptyCoroutineContext)) {
            emojis {
                registerEmojis()
            }

            context
        }

        val discordContext = WebDiscordContext(
            menuContext = MenuContext(interaction = null, jda = jda),
            discordToolKitContext = dtk,
        )

        val hds = HdsApiClient(HdsHttpClient.createDefault(BuildConfig.HDS_API_URL))
        val hmd = HmdApiClient(
            HmdHttpClient.createDefault(BuildConfig.HMD_API_URL),
            authenticationController = AuthenticationControllerFactory.None,
        )
        val repositories = hmd + hds

        embeddedServer(Netty, port = config.server.port) {
            install(IgnoreTrailingSlash)

            routing {
                context(discordContext) {
                    embedThumbnailRoutes(repositories.finishedGameRepository, repositories.sessionRepository)
                    sandboxRoute()
                    sessionRoutes(repositories.sessionRepository)
                    gameRoutes(repositories.finishedGameRepository)
                    profilesRoute(repositories.profileRepository)
                    watchPartyRoutes()

                    get("/{path...}") {
                        val path = call.request.path().trim('/')
                        call.respond(path)
                    }
                }
            }
        }.start(wait = true)
    } finally {
        jda.shutdownNow()
    }
}
