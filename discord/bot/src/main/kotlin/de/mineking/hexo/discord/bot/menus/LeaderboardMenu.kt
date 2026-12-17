package de.mineking.hexo.discord.bot.menus

import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.localization.localize
import de.mineking.discord.extensions.localization.translation
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.markdown.markdown
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.utils.heading
import de.mineking.hexo.discord.bot.utils.profile
import de.mineking.hexo.discord.bot.utils.reloadButton
import de.mineking.hexo.game.model.leaderboard.Leaderboard
import de.mineking.hexo.game.model.leaderboard.LeaderboardEntry
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.id
import dev.freya02.jda.emojis.unicode.Emojis
import net.dv8tion.jda.api.EmbedBuilder.ZERO_WIDTH_SPACE
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.separator.Separator
import net.dv8tion.jda.api.components.thumbnail.Thumbnail.Size
import net.dv8tion.jda.api.utils.MarkdownSanitizer

context(context: DiscordToolKitContext<HeXODiscordBot>)
fun MenuRuntime.leaderboardMenu(profileMenu: MessageMenu<ProfileId>) = registerMessageMenu("leaderboard") {
    localize()
    val localization = translation<LeaderboardMenuLocalization>()

    val details = action<List<String>>("details", defer = Defer.Reply(false)) {
        replyMenu(profileMenu, ProfileId(it.single()))
    }

    container {
        heading(Emojis.TROPHY, localization.title()) { reloadButton() }
        separator(Separator.Spacing.LARGE)

        renderOnly {
            val leaderboard = context.main.repositories.leaderboardRepository.getLeaderboard()
            leaderboardEntries(leaderboard)

            separator(Separator.Spacing.LARGE)
            actionRow {
                stringSelect(details, placeholder = localization.profileDetails()) {
                    leaderboard.entries.forEach {
                        option(
                            value = it.profile.id.value,
                            label = it.profile.displayName,
                            description = rawPlayerDetails(localization, it),
                        )
                    }
                }
            }
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private suspend fun ComponentScope<Section>.leaderboardEntries(leaderboard: Leaderboard) {
    val localization = translation<LeaderboardMenuLocalization>()
    leaderboard.entries.forEachIndexed { index, entry ->
        section(accessory = {
            thumbnail(entry.profile.avatarUrl ?: FALLBACK_IMAGE_URL, size = Size.MEDIUM)
        }) {
            text {
                h2 {
                    val rank = when (index) {
                        0 -> Emojis.FIRST_PLACE.formatted
                        1 -> Emojis.SECOND_PLACE.formatted
                        2 -> Emojis.THIRD_PLACE.formatted
                        else -> "${index + 1}."
                    }

                    text("$rank ")
                    profile(entry.profile)
                }

                playerDetails(localization, entry)

                h3(ZERO_WIDTH_SPACE)
                subtext(ZERO_WIDTH_SPACE)
            }
        }
    }
}

private fun rawPlayerDetails(localization: LeaderboardMenuLocalization, entry: LeaderboardEntry): String {
    val content = markdown {
        playerDetails(localization, entry)
    }
    return MarkdownSanitizer.sanitize(content, MarkdownSanitizer.SanitizationStrategy.REMOVE)
}

private fun MarkdownScope.playerDetails(localization: LeaderboardMenuLocalization, entry: LeaderboardEntry) {
    fun delimiter() = text(", ")

    fun property(label: String, value: String) {
        bold {
            code(value)
        }
        text(" $label")
    }

    property(localization.played(), "${entry.totalGames.total}")
    delimiter()

    property(localization.won(), "${entry.totalGames.won}")
    delimiter()

    property(localization.elo(), "${entry.rating.elo}")
}

@LocalizationBundle("leaderboard")
internal interface LeaderboardMenuLocalization {
    fun title(): String
    fun profileDetails(): String

    fun played(): String
    fun won(): String
    fun elo(): String
}
