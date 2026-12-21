package de.mineking.hexo.launcher.web.routes

import de.mineking.hexo.launcher.web.WebDiscordContext
import de.mineking.hexo.launcher.web.entityRoute
import de.mineking.hexo.launcher.web.notFoundDescription
import de.mineking.hexo.launcher.web.pageDescription
import de.mineking.hexo.launcher.web.web.BuildConfig
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.watchparty.client.WatchPartyClient
import de.mineking.hexo.watchparty.model.WatchPartyId
import dev.freya02.jda.emojis.unicode.Emojis
import io.ktor.server.routing.Route

context(context: WebDiscordContext)
internal fun Route.watchPartyRoutes() {
    val watchPartyClient = WatchPartyClient(publicUrl = "", apiUrl = BuildConfig.HMD_API_URL)
    entityRoute(path = "watchparty") { id ->
        val watchParty = watchPartyClient.getWatchParty(WatchPartyId(id))
        if (!watchParty.isSuccess()) {
            notFoundDescription("Watchparty Not Found", "The requested watchparty doesn't exist!")
            return@entityRoute
        }

        pageDescription(
            title = "Join Watchparty",
            emoji = Emojis.TV,
            description = "Join this watchparty to spectate sessions, games and work together in the sandbox!",
        )
    }
}
