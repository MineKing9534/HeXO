package de.mineking.hexo.launcher.web.routes

import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.collapsible
import de.mineking.discord.menu.message.components.group
import de.mineking.discord.menu.message.components.mediaGallery
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.hexo.discord.emojis.emoji
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FinishedGame
import de.mineking.hexo.game.model.game.FinishedGamePlayer
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.TournamentMatchSnapshot
import de.mineking.hexo.launcher.web.WebDiscordContext
import de.mineking.hexo.launcher.web.entityRoute
import de.mineking.hexo.launcher.web.notFoundDescription
import de.mineking.hexo.launcher.web.pageDescription
import de.mineking.hexo.launcher.web.web.BuildConfig
import de.mineking.hexo.utils.types.isSuccess
import dev.freya02.jda.emojis.unicode.Emojis
import io.ktor.http.encodeURLQueryComponent
import io.ktor.server.routing.Route
import net.dv8tion.jda.api.components.collapsible.Collapsible
import net.dv8tion.jda.api.components.separator.Separator
import kotlin.math.absoluteValue
import kotlin.time.Duration.Companion.seconds

context(context: WebDiscordContext)
internal fun Route.gameRoutes(repository: FinishedGameRepository) {
    entityRoute(path = "games") { id ->
        val game = repository.getGame(GameId(id))
        if (!game.isSuccess()) {
            notFoundDescription("Game Not Found", "The requested game doesn't exist!")
            return@entityRoute
        }

        pageDescription(
            title = "Game Review",
            description = null,
            emoji = game.value.gameOptions.mode.emoji,
            accessory = { thumbnail(embedThumbnailUrl("games", game.value.id.value)) },
        ) {
            (game.value.gameOptions.mode as? GameMode.Tournament)?.let {
                tournamentLine(it.tournament)
            }

            game.value.players.forEach {
                playerLine(game.value.result, it)
            }

            newline()
            line {
                code("${Emojis.TIMER_CLOCK.formatted} ${game.value.result.duration.inWholeSeconds.seconds}")
                text("\u2003")
                code("${Emojis.HOURGLASS.formatted} ${game.value.gameOptions.timeControl.format()}")
                text("\u2003")
                code(game.value.result.reason.format())
            }
        }

        separator(Separator.Spacing.LARGE, invisible = true)
        gamePreview(game.value)
    }
}

internal val GameMode.emoji get() = when (this) {
    is GameMode.Casual -> Emojis.SEEDLING
    is GameMode.Testing -> Emojis.TEST_TUBE
    is GameMode.Rated -> Emojis.TROPHY
    is GameMode.Tournament -> Emojis.DART
}

private fun GameFinishReason.format() = when (this) {
    is GameFinishReason.Regular -> "${Emojis.TROPHY.formatted} $length in a row"
    is GameFinishReason.Timeout -> "${Emojis.ALARM_CLOCK.formatted} Timeout"
    is GameFinishReason.Surrender -> "${Emojis.FLAG_WHITE.formatted} Surrender"
    is GameFinishReason.Disconnect -> "${Emojis.ELECTRIC_PLUG.formatted} Disconnect"
    is GameFinishReason.DrawAgreement -> "${Emojis.HANDSHAKE.formatted} Draw"
    is GameFinishReason.Terminated -> "${Emojis.WARNING.formatted} Terminated"
    is GameFinishReason.Abandoned -> "${Emojis.NO_ENTRY.formatted} Abandoned"
    is GameFinishReason.Aborted -> "${Emojis.NO_ENTRY.formatted} Aborted"
}

internal fun TimeControl.format() = when (this) {
    is TimeControl.Unlimited -> "Unlimited"
    is TimeControl.Match -> "Match $mainTime +$increment"
    is TimeControl.Turn -> "Turn $turnTime"
}

private suspend fun MessageComponentScope<Collapsible>.gamePreview(game: FinishedGame) {
    collapsible {
        group("Game Preview", "Expand to view the game board") {
            mediaGallery {
                item("${BuildConfig.HMD_API_URL}/render?type=png&notation=${game.url.encodeURLQueryComponent()}")
            }
        }
    }
}

internal fun MarkdownScope.tournamentLine(tournament: TournamentMatchSnapshot) {
    subtext {
        text("Tournament: ")
        link(tournament.tournament.info.name, url = tournament.tournament.info.url)

        if (tournament.matchInfo.bestOf > 1) {
            text(", G${tournament.matchInfo.currentGameNumber} (BO${tournament.matchInfo.bestOf})")
        }
    }
}

context(context: WebDiscordContext)
private fun MarkdownScope.playerLine(result: GameResult, player: FinishedGamePlayer) {
    line {
        emoji(player.color.emoji)
        text(" ${player.profile.displayName}")

        player.elo?.let { elo ->
            val eloChange = player.eloChange
                ?.let { "　[${if (it < 0) "▼" else "▲"} ${it.absoluteValue}]" }
                .orEmpty()
            text("　`$elo ELO$eloChange`", raw = true)
        }
        if (result.winner?.id == player.id) text(" :first_place:", raw = true)
    }
}
