package de.mineking.hexo.discord.emojis

import de.mineking.discord.emoji.EmojiKey
import de.mineking.discord.emoji.EmojiManager
import de.mineking.discord.emoji.EmojiProvider
import de.mineking.discord.emoji.EmojiRegistrar
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.extensions.SwitchEmojis
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.model.DataProvider
import net.dv8tion.jda.api.entities.Icon
import java.net.URI

fun EmojiManager.registerEmojis() {
    register(SwitchEmojis)
    register(PlayerEmojis)
    register(NotationEmojis)
    register(ThemeEmojis)
    register(IconEmojis)
    register(ProviderEmojis)
}

context(key: EmojiKey)
internal fun readEmojiFromResources(): Icon {
    val path = "emoji/${key.javaClass.simpleName.removeSuffix("Emojis").lowercase()}/${key.discordName}.png"

    val resource = requireNotNull(key.javaClass.classLoader.getResourceAsStream(path)) { "Emoji '$path' not found" }
    return resource.use { Icon.from(it) }
}

internal fun readEmojiFromUrl(url: String) = Icon.from(URI.create(url).toURL().openConnection().getInputStream())

enum class PlayerEmojis : EmojiProvider, EmojiKey {
    X,
    O,
    ;

    override val discordName = name.lowercase()
    override fun getImage() = readEmojiFromResources()

    companion object : EmojiRegistrar {
        override val namespace = "player"
        override val emojis = entries.associateWith { it }
    }
}

context(context: DiscordToolKitContext<*>)
val CellOwner.emoji get() = context.emojis[when (this) {
    CellOwner.X -> PlayerEmojis.X
    CellOwner.O -> PlayerEmojis.O
},]

enum class NotationEmojis : EmojiProvider, EmojiKey {
    CRN,
    MRN,
    Combined,
    HTTTX,
    Tyto,
    ;

    override val discordName = name.lowercase()
    override fun getImage() = readEmojiFromResources()

    companion object : EmojiRegistrar {
        override val namespace = "notation"
        override val emojis = entries.associateWith { it }
    }
}

enum class IconEmojis : EmojiProvider, EmojiKey {
    Send,
    Check,
    Selected,
    Delete,
    Create,
    Edit,
    Reload,
    Link,
    User,
    Shield,
    ShieldX,
    Back,
    View,
    Lock,
    Unlock,
    First,
    Previous,
    Dialog,
    Next,
    Last,
    Palette,
    Paintbrush,
    Number,
    ;

    override val discordName = name.lowercase()
    override fun getImage() = readEmojiFromResources()

    companion object : EmojiRegistrar {
        override val namespace = "icon"
        override val emojis = entries.associateWith { it }
    }
}

enum class ProviderEmojis(val provider: DataProvider) : EmojiProvider, EmojiKey {
    HMD(DataProvider.HMD),
    HDS(DataProvider.HDS),
    ;

    override val discordName = name.lowercase()
    override fun getImage() = readEmojiFromUrl(checkNotNull(provider.iconUrl))

    companion object : EmojiRegistrar {
        override val namespace = "provider"
        override val emojis = entries.associateWith { it }
    }
}

context(context: DiscordToolKitContext<*>)
val DataProvider.emoji get() = context.emojis[ProviderEmojis.entries.single { it.provider == this }]
