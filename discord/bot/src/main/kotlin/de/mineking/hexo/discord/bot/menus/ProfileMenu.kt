package de.mineking.hexo.discord.bot.menus

import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.localization.locale
import de.mineking.discord.extensions.localization.localize
import de.mineking.discord.extensions.localization.translation
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.collapsible
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.group
import de.mineking.discord.menu.message.components.mediaGallery
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state
import de.mineking.hexo.discord.bot.ErrorResponseMessage
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.utils.eloHistoryPlot
import de.mineking.hexo.discord.bot.utils.profile
import de.mineking.hexo.discord.bot.utils.reloadAction
import de.mineking.hexo.discord.bot.utils.reloadButton
import de.mineking.hexo.discord.bot.utils.viewButton
import de.mineking.hexo.game.model.profile.ProfileGameStatistics
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.ProfileRatingHistory
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.utils.types.orElse
import dev.freya02.jda.emojis.unicode.Emojis
import net.dv8tion.jda.api.EmbedBuilder.ZERO_WIDTH_SPACE
import net.dv8tion.jda.api.components.MessageContentComponent
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.separator.Separator
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.utils.FileUpload
import net.dv8tion.jda.api.utils.TimeFormat
import org.jetbrains.kotlinx.kandy.letsplot.export.toPNG
import kotlin.math.roundToInt
import kotlin.time.toJavaInstant

internal const val FALLBACK_IMAGE_URL = "https://cdn.discordapp.com/embed/avatars/0.png?size=128"

context(context: DiscordToolKitContext<HeXODiscordBot>)
fun MenuRuntime.profileMenu() = registerMessageMenu<ProfileId>("profile") {
    localize()
    val localization = translation<ProfileMenuLocalization>()

    val reloadAction = reloadAction()

    val id by state(fromInput { input })

    renderOnly {
        val profile = context.main.repositories.profileRepository.getProfile(id).orElse {
            localization.profileNotFound().throwValidationError(id.value)
        }

        container {
            profileSummary(profile)
            profile.statistics.rating?.let { eloGraph(it) }

            separator(Separator.Spacing.LARGE, invisible = profile.statistics.rating != null)
            actionRow {
                viewButton(profile.provider, profile.url)
                reloadButton(reloadAction)
            }
        }
    }
}

context(_: DiscordToolKitContext<*>)
private suspend fun ComponentScope<Section>.profileSummary(profile: ProfileWithStatistics) {
    section(accessory = { thumbnail(profile.avatarUrl ?: FALLBACK_IMAGE_URL) }) {
        text {
            h1 {
                if (profile.statistics.rating != null) {
                    val rank = when (profile.statistics.rating?.current?.worldRank) {
                        1 -> Emojis.FIRST_PLACE.formatted
                        2 -> Emojis.SECOND_PLACE.formatted
                        3 -> Emojis.THIRD_PLACE.formatted
                        null -> "[:question:]"
                        else -> "[#${profile.statistics.rating?.current?.worldRank}]"
                    }

                    text("$rank ")
                }

                profile(profile)
            }
        }

        profileStatistics(profile)
    }
}

context(_: DiscordToolKitContext<*>)
private fun ComponentScope<TextDisplay>.profileStatistics(profile: ProfileWithStatistics) {
    val localization = translation<ProfileMenuLocalization>()

    fun MarkdownScope.line(label: String, value: String, raw: Boolean = false) {
        line {
            bold("$label: ")
            text(value, raw = raw)
        }
    }

    fun MarkdownScope.gameStats(stats: ProfileGameStatistics) {
        line(localization.gamesPlayedLabel(), "${stats.total}")
        line(localization.gamesWonLabel(), localization.gamesWonValue(stats.won, stats.total, (stats.winRate * 100).roundToInt()))
        line(localization.streakLabel(), localization.streakValue(stats.currentWinStreak, stats.longestWinStreak))
    }

    text {
        line(localization.memberSinceLabel(), TimeFormat.DATE_SHORT.format(profile.registeredAt.toJavaInstant()), raw = true)

        newline()
        h3(":seedling: ${localization.overallGames()}")
        gameStats(profile.statistics.totalGames)

        if (profile.statistics.rating != null) {
            newline()
            h3(":trophy: ${localization.rankedGames()}")
            gameStats(profile.statistics.ratedGames)
        }
    }
}

context(_: DiscordToolKitContext<*>)
private suspend fun ComponentScope<MessageContentComponent>.eloGraph(history: ProfileRatingHistory) {
    if (history.history.isEmpty()) return

    val plot = history.eloHistoryPlot(locale, translation())
    val upload = FileUpload.fromData(plot.toPNG(), "elo_history.png")

    val localization = translation<ProfileMenuLocalization>()

    text {
        line(ZERO_WIDTH_SPACE)
        h3(":chart_with_upwards_trend: ${localization.eloGraphLabel()}", raw = true)
    }
    collapsible {
        group(localization.eloGraphDescription()) {
            mediaGallery {
                item(upload)
            }
        }
    }
}

@LocalizationBundle("profile")
internal interface ProfileMenuLocalization {
    fun memberSinceLabel(): String

    fun eloGraphLabel(): String
    fun eloGraphDescription(): String

    fun peakLabel(): String
    fun currentLabel(): String

    fun overallGames(): String
    fun rankedGames(): String

    fun gamesPlayedLabel(): String
    fun gamesWonLabel(): String
    fun gamesWonValue(won: Int, total: Int, winRate: Int): String
    fun streakLabel(): String
    fun streakValue(current: Int, longest: Int): String

    fun profileNotFound(): ErrorResponseMessage<String>
}
