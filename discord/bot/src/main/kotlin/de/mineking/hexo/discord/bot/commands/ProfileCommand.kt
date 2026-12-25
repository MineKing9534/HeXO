package de.mineking.hexo.discord.bot.commands

import de.mineking.discord.LocalizedString
import de.mineking.discord.command.CommandRegistrationScope
import de.mineking.discord.command.ReplyMode
import de.mineking.discord.command.SlashCommandBuilder
import de.mineking.discord.command.option.CommandChoice
import de.mineking.discord.command.option.OptionRequirement
import de.mineking.discord.command.option.optional
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.localization.localizedWith
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.menu.message.MessageMenu
import de.mineking.hexo.discord.bot.ErrorResponseMessage
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.throwValidationError
import de.mineking.hexo.discord.bot.userId
import de.mineking.hexo.discord.bot.utils.truncateWithEllipsis
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.profile.getProfileByDiscord
import de.mineking.hexo.game.model.profile.getProfileByName
import de.mineking.hexo.utils.coroutines.FirstSuccessStrategy
import de.mineking.hexo.utils.coroutines.awaitFirstSuccess
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.orElse
import net.dv8tion.jda.api.interactions.commands.Command

context(context: DiscordToolKitContext<HeXODiscordBot>)
fun CommandRegistrationScope.profileCommand(profileMenu: MessageMenu<ProfileId>) = localizedWith<ProfileCommandLocalization> {
    slashCommand("profile", localized { description() }) {
        val profile = profileIdOption("name", localized { optionDescription() }, optional {
            context.main.repositories.profileRepository
                .getProfileByDiscord(interaction.user.userId)
                .orElse { bind().profileNotLinked().throwValidationError() }
                .id
        })

        execute(ReplyMode.Defer(false)) {
            replyMenu(profileMenu, profile.value())
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private fun <T> SlashCommandBuilder.profileIdOption(
    name: String,
    description: LocalizedString,
    requirement: OptionRequirement<ProfileId, T>,
) = stringOption(name, description, requirement.mapInput { input ->
    awaitFirstSuccess(
        { context.main.repositories.profileRepository.getProfile(ProfileId(input.substringAfterLast("/"))) },
        { context.main.repositories.profileRepository.getProfileByName(input) },
        strategy = FirstSuccessStrategy.INPUT_ORDER,
    ).map { it.id }
        .orElse { ProfileId(input) }
}) {
    autocomplete {
        val search = context.main.repositories.profileRepository.getProfilesByName(focusedText)
        search.map {
            val providerLabel = it.provider?.label
            val suffix = providerLabel?.let { label -> " • $label" }.orEmpty()
            val displayName = it.displayName.truncateWithEllipsis(Command.Choice.MAX_NAME_LENGTH - suffix.length)

            CommandChoice(value = it.id.value, label = displayName + suffix)
        }
    }
}

@LocalizationBundle("slash", ".profile")
internal interface ProfileCommandLocalization {
    fun description(): String
    fun optionDescription(): String

    fun profileNotLinked(): ErrorResponseMessage<Unit>
}
