package de.mineking.hexo.discord.bot.commands

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.SlashCommandBuilder
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.option.CommandOption
import de.mineking.discord.command.option.OptionRequirement
import de.mineking.discord.command.option.required
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.localization.localizedWith
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.menus.GameMenuParameter
import de.mineking.hexo.game.model.game.FinishedGameSnapshot
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.utils.cache.CacheConfiguration
import de.mineking.hexo.utils.cache.EvictionStrategy
import de.mineking.hexo.utils.cache.ExpirationStrategy
import de.mineking.hexo.utils.cache.InMemoryCache
import de.mineking.hexo.utils.cache.entries
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.orNull
import kotlinx.coroutines.flow.toList
import java.text.BreakIterator
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaInstant

private const val MAX_AUTOCOMPLETE_LABEL_LENGTH = 100

context(_: DiscordToolKitContext<HeXODiscordBot>)
fun CommandRegistrationScope.gameCommand(gameMenu: MessageMenu<GameMenuParameter>) = localizedWith<GameCommandLocalization> {
    slashCommand("game", localized { description() }) {
        val id = gameOption("id", localized { optionDescription() }, required())

        execute(ReplyMode.Defer(false)) {
            replyMenu(gameMenu, GameMenuParameter(id.value(), Int.MAX_VALUE))
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private fun <T> SlashCommandBuilder.gameOption(
    name: String,
    description: LocalizedString,
    requirement: OptionRequirement<GameId, T>,
): CommandOption<T> {
    val cache = InMemoryCache<String, List<FinishedGameSnapshot>>(CacheConfiguration(
        sizeLimit = 20.entries,
        expiration = ExpirationStrategy.AfterWrite(3.minutes),
        evictionStrategy = EvictionStrategy.LeastFrequentlyUsed,
    ))

    return stringOption(name, description, requirement.mapInput {
        GameId(it.split("/").last())
    }) {
        autocomplete {
            cache.getOrPut(focusedText.trim()) { search ->
                loadGamesForAutocomplete(search)
            }.map { game -> game.toAutocompleteChoice(interaction.userLocale.toLocale()) }
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private suspend fun loadGamesForAutocomplete(search: String): List<FinishedGameSnapshot> {
    if (search.isBlank()) {
        return context.main.repositories.finishedGameRepository
            .getGlobalHistory(Selector.limit(20))
            .toList()
    }

    return context.main.repositories.profileRepository.getProfilesByName(search)
        .firstOrNull()
        ?.let { context.main.repositories.finishedGameRepository.getProfileHistory(it.id, Selector.limit(20)) }
        ?.map { it.toList() }
        ?.orNull()
        ?: emptyList()
}

private fun FinishedGameSnapshot.toAutocompleteChoice(locale: Locale): CommandChoice<String> {
    val players = players.joinToString(" — ") { player ->
        if (player.id == result.winner?.id) {
            player.profile.displayName.toUnicodeBold()
        } else {
            player.profile.displayName
        }
    }

    val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        .withLocale(locale)
        .format(startedAt.toJavaInstant().atZone(ZoneOffset.UTC))

    val metadata = " • $date • ${id.value.takeLast(6)}"
    val label = players.truncateAutocompleteLabel(MAX_AUTOCOMPLETE_LABEL_LENGTH - metadata.length) + metadata

    return CommandChoice(id.value, label = label)
}

private fun String.toUnicodeBold() = buildString(length) {
    for (character in this@toUnicodeBold) {
        when (character) {
            in 'A'..'Z' -> appendCodePoint(0x1D400 + (character - 'A'))
            in 'a'..'z' -> appendCodePoint(0x1D41A + (character - 'a'))
            in '0'..'9' -> appendCodePoint(0x1D7CE + (character - '0'))
            else -> append(character)
        }
    }
}

private fun String.truncateAutocompleteLabel(maxLength: Int): String {
    if (length <= maxLength) return this

    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(this)
    return substring(0, iterator.preceding(maxLength.coerceAtLeast(1))) + "…"
}

@LocalizationBundle("command", ".game")
internal interface GameCommandLocalization {
    fun description(): String
    fun optionDescription(): String
}
