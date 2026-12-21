package de.mineking.hexo.discord.bot.utils

import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.localization.translation
import de.mineking.discord.localization.LocalizationBundle
import de.mineking.discord.menu.Action
import de.mineking.discord.menu.DeclarationScope
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.message.components.linkButton
import de.mineking.discord.menu.message.components.linkItem
import de.mineking.hexo.discord.emojis.IconEmojis
import de.mineking.hexo.discord.emojis.emoji
import de.mineking.hexo.game.model.DataProvider
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.overflowmenu.OverflowMenuGroupChildComponent
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent

fun DeclarationScope.reloadAction() = action("reload") { rerender() }

context(context: DiscordToolKitContext<*>)
fun ComponentScope<Button>.reloadButton(
    action: Action<GenericInteractionCreateEvent, Unit> = reloadAction(),
) {
    val localization = translation<ComponentsLocalization>()
    button(action, emoji = context.emojis[IconEmojis.Reload], label = localization.reloadLabel())
}

context(context: DiscordToolKitContext<*>)
fun ComponentScope<Button>.backButton(action: Action<GenericInteractionCreateEvent, Unit>) {
    val localization = translation<ComponentsLocalization>()
    button(action, emoji = context.emojis[IconEmojis.Back], label = localization.backLabel())
}

context(context: DiscordToolKitContext<*>)
fun ComponentScope<Button>.viewButton(provider: DataProvider?, url: String) {
    val localization = translation<ComponentsLocalization>()
    linkButton(url, label = localization.viewLabel(), emoji = provider?.emoji ?: context.emojis[IconEmojis.View])
}

context(context: DiscordToolKitContext<*>)
fun ComponentScope<OverflowMenuGroupChildComponent>.viewItem(provider: DataProvider?, url: String) {
    val localization = translation<ComponentsLocalization>()
    linkItem(url, label = localization.viewLabel(), emoji = provider?.emoji ?: context.emojis[IconEmojis.View])
}

@LocalizationBundle("components")
interface ComponentsLocalization {
    fun reloadLabel(): String
    fun backLabel(): String
    fun viewLabel(): String
}
