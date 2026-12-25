package de.mineking.hexo.launcher.web.routes

import de.mineking.discord.DiscordColor
import de.mineking.discord.markdown.escapeMarkdown
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionRepository
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.launcher.web.WebDiscordContext
import de.mineking.hexo.launcher.web.color
import de.mineking.hexo.launcher.web.entityRoute
import de.mineking.hexo.launcher.web.notFoundDescription
import de.mineking.hexo.launcher.web.pageDescription
import de.mineking.hexo.utils.types.isSuccess
import dev.freya02.jda.emojis.unicode.Emojis
import io.ktor.server.routing.Route

context(context: WebDiscordContext)
internal fun Route.sessionRoutes(repository: SessionRepository) {
    entityRoute(path = "sessions") { id ->
        val session = repository.getSession(SessionId(id))
        if (!session.isSuccess()) {
            notFoundDescription("Session Not Found", "The requested session doesn't exist!")
            return@entityRoute
        }

        fun player(index: Int): String {
            val player = session.value.players[index]
            return "**${escapeMarkdown(player.profile.displayName)}**${player.elo?.let { " ($it ELO)" }.orEmpty()}"
        }

        val (titlePrefix, description) = when {
            session.value.state is SessionState.Closed -> "Review" to when (session.value.players.size) {
                2 -> "Review games between ${player(0)} and ${player(1)}."
                else -> "Review the games played in this session."
            }
            session.value.players.isEmpty() -> "Watch" to "Waiting for players to join..."
            session.value.players.size == 1 -> "Join" to "${player(0)} is waiting for an opponent"
            session.value.players.size == 2 -> "Watch" to "Watch ${player(0)} vs. ${player(1)} compete"
            else -> error("")
        }

        val options = session.value.gameOptions

        color(DiscordColor(0xfbc139))
        pageDescription(
            title = "$titlePrefix ${options.visibility.name.lowercase()} session",
            description = null,
            emoji = session.value.gameOptions.mode.emoji,
            accessory = { thumbnail(embedThumbnailUrl("sessions", session.value.id.value)) },
        ) {
            (session.value.gameOptions.mode as? GameMode.Tournament)?.let {
                tournamentLine(it.tournament)
            }

            options.mode.modeDescription()?.let {
                subtext(it)
            }

            line(description, raw = true)
            newline()
            line {
                code("${Emojis.HOURGLASS.formatted} ${options.timeControl.format()}")
                text("\u2003")
                code("${session.value.gameOptions.mode.emoji.formatted} ${session.value.gameOptions.mode.modeLabel()}")
            }
        }
    }
}

private fun GameMode.modeDescription() = when (this) {
    is GameMode.Casual -> "Casual games count toward statistics and history but do not affect rating."
    is GameMode.Testing -> "Testing games affect neither statistics nor rating and stay in session history only."
    is GameMode.Rated -> "Rated games affect your rating and count toward rated statistics and game history."
    is GameMode.Tournament -> null
}

private fun GameMode.modeLabel() = when (this) {
    is GameMode.Casual -> "Casual"
    is GameMode.Testing -> "Testing"
    is GameMode.Rated -> "Rated"
    is GameMode.Tournament -> "Tournament"
}
