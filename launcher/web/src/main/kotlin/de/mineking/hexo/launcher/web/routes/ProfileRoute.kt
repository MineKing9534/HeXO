package de.mineking.hexo.launcher.web.routes

import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.hexo.discord.emojis.emoji
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileRepository
import de.mineking.hexo.launcher.web.WebDiscordContext
import de.mineking.hexo.launcher.web.entityRoute
import de.mineking.hexo.launcher.web.notFoundDescription
import de.mineking.hexo.launcher.web.pageDescription
import de.mineking.hexo.utils.types.isSuccess
import io.ktor.server.routing.Route

context(context: WebDiscordContext)
internal fun Route.profilesRoute(profiles: ProfileRepository) {
    entityRoute(path = "profiles") { id ->
        val profile = profiles.getProfile(ProfileId(id))
        if (!profile.isSuccess()) {
            notFoundDescription("Profile Not Found", "The requested profile doesn't exist!")
            return@entityRoute
        }

        pageDescription(
            title = profile.value.displayName,
            description = "View ${profile.value.displayName}'s statistics and completed games.",
            emoji = profile.value.provider?.emoji,
            accessory = {
                profile.value.avatarUrl?.let {
                    thumbnail(it)
                }
            },
        ) {
            newline()
        }
    }
}
