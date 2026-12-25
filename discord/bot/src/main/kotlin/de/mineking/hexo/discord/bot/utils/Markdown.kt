package de.mineking.hexo.discord.bot.utils

import de.mineking.discord.emoji.EmojiKey
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.menu.components.ComponentScope
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.section
import de.mineking.hexo.discord.core.jda
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.section.SectionAccessoryComponent
import net.dv8tion.jda.api.entities.emoji.Emoji

context(context: DiscordToolKitContext<*>)
suspend fun ComponentScope<Section>.heading(
    emoji: EmojiKey,
    text: String,
    description: (MarkdownScope.() -> Unit)? = null,
    accessory: suspend ComponentScope<SectionAccessoryComponent>.() -> Unit,
) = heading(context.emojis[emoji], text, description, accessory)

suspend fun ComponentScope<Section>.heading(
    emoji: Emoji,
    text: String,
    description: (MarkdownScope.() -> Unit)? = null,
    accessory: suspend ComponentScope<SectionAccessoryComponent>.() -> Unit,
) {
    section(accessory) {
        text {
            heading(emoji, text)
            description?.invoke(this)
        }
    }
}

context(context: DiscordToolKitContext<*>)
fun MarkdownScope.heading(emoji: EmojiKey, text: String) = heading(context.emojis[emoji], text)

fun MarkdownScope.heading(emoji: Emoji, text: String) {
    h1 {
        emoji(emoji)
        text(" $text")
    }
}

fun MarkdownScope.profile(profile: ProfileSnapshot) {
    // Mention-only unfortunately doesn't work since they don't render for uncached users

    text(profile.displayName)

    val discordId = profile.discordId
    if (discordId != null) {
        text(" (")
        mention(discordId.jda)
        text(")")
    }
}
