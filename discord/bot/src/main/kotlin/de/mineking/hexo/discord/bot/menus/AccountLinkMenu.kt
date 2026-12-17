package de.mineking.hexo.discord.bot.menus

import de.mineking.discord.DiscordColor
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.components.RequiredCheckboxLocalization
import de.mineking.discord.extensions.components.requiredCheckbox
import de.mineking.discord.extensions.localization.localizeForUser
import de.mineking.discord.extensions.localization.translation
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.markdown.GuildNavigation
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.linkButton
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.separator
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.discord.menu.modal.ModalRenderScope
import de.mineking.discord.menu.renderOrElse
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.submodal
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.IconEmojis
import de.mineking.hexo.discord.bot.userId
import de.mineking.hexo.discord.bot.utils.heading
import de.mineking.hexo.discord.bot.utils.reloadButton
import de.mineking.hexo.discord.core.DiscordUserId
import de.mineking.hexo.game.model.profile.ProfileIdentifier
import de.mineking.hexo.game.model.profile.ProfileWithStatistics
import de.mineking.hexo.utils.types.orNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import net.dv8tion.jda.api.components.MessageContentComponent
import net.dv8tion.jda.api.components.buttons.ButtonStyle
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.separator.Separator
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent

context(context: DiscordToolKitContext<HeXODiscordBot>)
fun MenuRuntime.accountLinkMenu() = registerMessageMenu("link") {
    localizeForUser()
    val localization = translation<AccountLinkMenuLocalization>()

    val interaction = requireInteraction()
    val (profile, isAuthorized) = renderOrElse(null to false) {
        loadAccountLinkState(interaction.user.userId)
    }

    val accentColor = when {
        profile != null && isAuthorized -> 0x22C55E
        profile != null || isAuthorized -> 0xF59E0B
        else -> 0xEF4444
    }

    container(accentColor = DiscordColor(accentColor)) {
        heading(IconEmojis.Link, localization.title()) {
            reloadButton()
        }

        separator(Separator.Spacing.LARGE)

        if (profile != null) {
            accountProfileSection(profile)
        } else {
            text {
                line {
                    emoji(context.emojis[IconEmojis.User])
                    text(" ")
                    bold("${localization.profileLabel()} · ${localization.profileNotLinkedLabel()}")
                }
                subtext(localization.profileNotLinkedHint(), raw = true)
            }
        }

        separator(Separator.Spacing.LARGE)
        discordAuthSection(isAuthorized)

        if (profile != null && isAuthorized) {
            linkedRolesSection()
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private suspend fun loadAccountLinkState(user: DiscordUserId) = coroutineScope {
    val profile = async {
        context.main.repositories.profileRepository
            .getProfile(ProfileIdentifier.Discord(user))
            .orNull()
    }

    val isAuthorized = async {
        context.main.discordUserAuthenticationRepository?.hasTokens(user) ?: false
    }

    profile.await() to isAuthorized.await()
}

context(context: DiscordToolKitContext<*>)
private suspend fun MessageComponentScope<Section>.accountProfileSection(profile: ProfileWithStatistics) {
    val localization = translation<AccountLinkMenuLocalization>()

    section(accessory = { thumbnail(profile.avatarUrl ?: FALLBACK_IMAGE_URL) }) {
        text {
            h3 {
                emoji(context.emojis[IconEmojis.User])
                text(" ${localization.profileLabel()}")
            }
            h2 {
                link(profile.displayName, url = profile.url)
            }
            subtext(localization.profileLinkedDescription())
        }
    }
}

context(_: DiscordToolKitContext<*>)
private fun MessageComponentScope<MessageContentComponent>.linkedRolesSection() {
    val localization = translation<AccountLinkMenuLocalization>()
    val linkedRoles = requireInteraction().guild?.takeIf { !it.isDetached }
        ?.roles?.filter { it.tags.isLinkedRole }.orEmpty()

    if (linkedRoles.isNotEmpty()) {
        separator(Separator.Spacing.LARGE)
        text {
            h3(localization.linkedRoles())
            line {
                linkedRoles.forEachIndexed { index, role ->
                    if (index > 0) bold(" · ")
                    guildNavigation(GuildNavigation.LinkedRole(role))
                }
            }
        }
    }
}

context(context: DiscordToolKitContext<HeXODiscordBot>)
private suspend fun MessageComponentScope<Section>.discordAuthSection(isAuthorized: Boolean) {
    val localization = translation<AccountLinkMenuLocalization>()

    val revoke = submodalAction("revoke") {
        title(localization.revokeConfirmTitle())
        text(localization.revokeConfirmNote(), raw = true)
        requiredCheckbox(localization = localization.revokeConfirmLabel())

        onSubmit {
            context.main.discordUserAuthenticationRepository?.revoke(interaction.user.userId)
        }
    }

    section(accessory = {
        if (isAuthorized) {
            button(
                revoke,
                style = ButtonStyle.DANGER,
                label = localization.revoke(),
                emoji = context.emojis[IconEmojis.Unlock],
            )
        } else {
            linkButton(
                url = "${context.main.publicUrl}/linked-roles",
                label = localization.authorize(),
                emoji = context.emojis[IconEmojis.Lock],
            )
        }
    }) {
        text {
            val status = if (isAuthorized) {
                localization.discordAccessAuthorized()
            } else {
                localization.discordAccessNotAuthorized()
            }
            h3 {
                emoji(context.emojis[if (isAuthorized) IconEmojis.Shield else IconEmojis.ShieldX])
                text(" ${localization.discordAccessLabel()} · $status")
            }
            if (isAuthorized) {
                subtext(localization.authorizedDescription(), raw = true)
            } else {
                subtext(localization.notAuthorizedDescription(), raw = true)
                newline()
                subtext(localization.refreshHint(), raw = true)
            }
        }
    }
}

private fun MessageComponentScope<*>.submodalAction(
    name: String,
    body: suspend ModalRenderScope<Unit>.() -> Unit,
): Action<GenericInteractionCreateEvent, Unit> {
    val modal = submodal(name, defer = Defer.Edit) {
        body()
        onSubmit {
            if (!hasReply) replaceParent()
        }
    }

    return action(name, defer = Defer.None) {
        replyModal(modal)
    }
}

@LocalizationBundle("accountLink")
internal interface AccountLinkMenuLocalization {
    fun title(): String

    fun profileLabel(): String
    fun profileLinkedDescription(): String
    fun profileNotLinkedLabel(): String
    fun profileNotLinkedHint(): String
    fun discordAccessLabel(): String
    fun discordAccessAuthorized(): String
    fun discordAccessNotAuthorized(): String

    fun authorize(): String
    fun authorizedDescription(): String
    fun notAuthorizedDescription(): String
    fun refreshHint(): String

    fun revoke(): String
    fun revokeConfirmTitle(): String
    fun revokeConfirmNote(): String
    fun revokeConfirmLabel(): RequiredCheckboxLocalization<Unit>

    fun linkedRoles(): String
}
