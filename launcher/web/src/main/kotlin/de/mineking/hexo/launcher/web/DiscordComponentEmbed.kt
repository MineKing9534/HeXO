package de.mineking.hexo.launcher.web

import de.mineking.discord.DiscordColor
import de.mineking.discord.InternalDiscordToolKitApi
import de.mineking.discord.extensions.DiscordToolKitContext
import de.mineking.discord.markdown.MarkdownScope
import de.mineking.discord.menu.MenuScope
import de.mineking.discord.menu.components.ContextKey
import de.mineking.discord.menu.components.persistContext
import de.mineking.discord.menu.components.provides
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.components.value
import de.mineking.discord.menu.message.RenderedMessage
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.collectMessage
import de.mineking.discord.menu.message.components.container
import de.mineking.discord.menu.message.components.section
import de.mineking.discord.menu.message.components.thumbnail
import de.mineking.discord.menu.runtime.MenuContext
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.hexo.launcher.web.web.BuildConfig
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.html.TagConsumer
import kotlinx.html.meta
import kotlinx.html.script
import kotlinx.html.stream.appendHTML
import kotlinx.html.unsafe
import net.dv8tion.jda.api.components.MessageContentComponent
import net.dv8tion.jda.api.components.container.Container
import net.dv8tion.jda.api.components.container.ContainerChildComponent
import net.dv8tion.jda.api.components.section.SectionAccessoryComponent
import net.dv8tion.jda.api.components.thumbnail.Thumbnail
import net.dv8tion.jda.api.components.utils.ComponentSerializer
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.utils.data.DataObject

private val logger = KotlinLogging.logger {}

private const val OPEN_GRAPH_PLACEHOLDER = "<!-- HEXO_OPEN_GRAPH -->"
private const val DEFAULT_PAGE_TITLE = "HeXO · Play, Analyse, Connect"
private const val DEFAULT_PAGE_DESCRIPTION =
    "Connect six consecutive tiles in a row on a hexagonal grid to win. Host or watch a live session or review past games!"

internal class WebDiscordContext(
    val menuContext: MenuContext,
    discordToolKitContext: DiscordToolKitContext<Unit>,
) : DiscordToolKitContext<Unit> by discordToolKitContext

internal typealias WebPageEmbedBuilder = suspend MessageComponentScope<ContainerChildComponent>.() -> Unit

private val ColorContextKey = ContextKey<DiscordColor?>(null)

fun MenuScope.color(color: DiscordColor?) {
    persistContext(ColorContextKey provides color)
}

@OptIn(InternalDiscordToolKitApi::class)
internal suspend fun MessageComponentScope<MessageContentComponent>.pageDescription(
    title: String = DEFAULT_PAGE_TITLE,
    description: String? = DEFAULT_PAGE_DESCRIPTION,
    emoji: Emoji? = null,
    accessory: suspend MessageComponentScope<SectionAccessoryComponent>.() -> Unit = {},
    body: suspend MarkdownScope.() -> Unit = {},
) {
    val (accessoryScope, _) = collectMessage(accessory)
    suspend fun MarkdownScope.content() {
        h1 {
            if (emoji != null) {
                emoji(emoji)
                text(" ")
            }
            text(title)
        }
        if (description != null) line(description)
        body()
    }

    if (accessoryScope.nodes.isEmpty()) {
        text { content() }
    } else {
        section(
            accessory = { append(accessoryScope.nodes.single()) },
            content = { text { content() } },
        )
    }
}

internal fun MessageComponentScope<Thumbnail>.favicon() {
    thumbnail("${BuildConfig.HMD_API_URL.trimEnd('/').removeSuffix("/api")}/favicon.png")
}

internal val NOT_FOUND_COLOR = DiscordColor(0xDB2B14)

suspend fun MessageComponentScope<MessageContentComponent>.notFoundDescription(title: String, description: String) {
    color(NOT_FOUND_COLOR)
    pageDescription(title, description, accessory = { favicon() })
}

private suspend fun MessageComponentScope<MessageContentComponent>.defaultPageDescription() {
    color(DiscordColor(0x38BDF8))
    pageDescription(accessory = { favicon() })
}

context(context: WebDiscordContext)
internal suspend fun String.injectPageHead(embedBuilder: WebPageEmbedBuilder? = null) = replaceFirst(
    OPEN_GRAPH_PLACEHOLDER,
    renderPageHead(embedBuilder),
)

context(context: WebDiscordContext)
private suspend fun renderPageHead(embedBuilder: WebPageEmbedBuilder? = null): String {
    val rendered = embedBuilder
        ?.let { renderCustomEmbed(it) }
        ?: renderCustomEmbed { defaultPageDescription() }

    val componentJson = rendered?.let { renderComponentEmbed(it) }

    return renderHeadTags(componentJson)
}

@Suppress("TooGenericExceptionCaught")
@OptIn(InternalDiscordToolKitApi::class)
context(context: WebDiscordContext)
private suspend fun renderCustomEmbed(builder: WebPageEmbedBuilder): RenderedMessage? = try {
    MenuRuntime().renderGlobalReply(context.menuContext) {
        val (children, _) = collectMessage(builder)

        container(accentColor = ColorContextKey.value) {
            children.nodes.forEach {
                append(it)
            }
        }
    }
} catch (e: Exception) {
    currentCoroutineContext().ensureActive()
    logger.warn(e) { "Failed to render custom Discord component embed" }
    null
}

@Suppress("TooGenericExceptionCaught")
private suspend fun renderComponentEmbed(rendered: RenderedMessage): String? = try {
    val container = rendered.components.single() as Container

    val component = ComponentSerializer().serialize(container)
    return DataObject.empty().put("component", component).toString()
} catch (e: Exception) {
    currentCoroutineContext().ensureActive()
    logger.warn(e) { "Failed to serialize Discord component embed" }
    null
}

private fun renderHeadTags(componentJson: String?): String = buildString {
    with(appendHTML(prettyPrint = true)) {
        openGraphMeta("og:type", "website")
        openGraphMeta("og:site_name", DEFAULT_PAGE_TITLE)
        openGraphMeta("og:title", DEFAULT_PAGE_TITLE)
        meta(name = "description", content = DEFAULT_PAGE_DESCRIPTION)
        openGraphMeta("og:description", DEFAULT_PAGE_DESCRIPTION)

        componentJson?.let { discordComponentEmbed(it) }
    }
}

private fun TagConsumer<*>.discordComponentEmbed(json: String) {
    script {
        attributes["id"] = "discord:component-embed"
        attributes["type"] = "application/json"
        unsafe { raw(json.escapeForScriptElement()) }
    }
}

private fun String.escapeForScriptElement(): String =
    replace("&", "\\u0026")
        .replace("<", "\\u003c")
        .replace(">", "\\u003e")

private fun TagConsumer<*>.openGraphMeta(property: String, content: String) {
    meta {
        attributes["property"] = property
        attributes["content"] = content
    }
}
