package de.mineking.hexo.launcher.web.routes

import de.mineking.discord.menu.message.components.collapsible
import de.mineking.discord.menu.message.components.group
import de.mineking.discord.menu.message.components.mediaGallery
import de.mineking.discord.menu.message.components.separator
import de.mineking.hexo.board.HexoNotationException
import de.mineking.hexo.board.binary.EncodedBoard
import de.mineking.hexo.board.binary.decode
import de.mineking.hexo.board.binary.encodeBinary
import de.mineking.hexo.launcher.web.NOT_FOUND_COLOR
import de.mineking.hexo.launcher.web.WebDiscordContext
import de.mineking.hexo.launcher.web.color
import de.mineking.hexo.launcher.web.pageDescription
import de.mineking.hexo.launcher.web.respondPage
import de.mineking.hexo.launcher.web.web.BuildConfig
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import net.dv8tion.jda.api.components.separator.Separator

context(context: WebDiscordContext)
internal fun Route.sandboxRoute() {
    get("sandbox") {
        val position = call.queryParameters["position"]
        call.respondPage(resource = "web/sandbox/index.html") {
            val (description, imageUrl) = if (position == null) {
                "Explore HeXO locally with the ability to freely interact with the board" to null
            } else {
                try {
                    val encoded = EncodedBoard.fromString(position).decode().encodeBinary().toString()
                    "Explore this position in the sandbox" to "${BuildConfig.HMD_API_URL}/render?type=png&encoded=$encoded"
                } catch (_: HexoNotationException) {
                    color(NOT_FOUND_COLOR)
                    "Invalid sandbox position" to null
                }
            }

            pageDescription(
                title = "Sandbox Mode",
                description = description,
            )

            if (imageUrl != null) {
                separator(Separator.Spacing.LARGE, invisible = true)
                collapsible {
                    group("Preview", "Expand to see a preview of this sandbox position") {
                        mediaGallery {
                            item(imageUrl)
                        }
                    }
                }
            }
        }
    }
}
