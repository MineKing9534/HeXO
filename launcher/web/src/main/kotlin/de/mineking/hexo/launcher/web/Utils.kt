package de.mineking.hexo.launcher.web

import de.mineking.discord.menu.message.components.MessageComponentScope
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondResource
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail
import net.dv8tion.jda.api.components.container.ContainerChildComponent

context(context: WebDiscordContext)
internal fun Route.entityRoute(
    path: String,
    entityEmbed: suspend MessageComponentScope<ContainerChildComponent>.(String) -> Unit,
) {
    route(path) {
        get { call.respondPage("web/$path/index.html") }

        get("{id}") {
            val id = call.parameters.getOrFail("id")
            call.respondPage(
                resource = "web/$path/dynamic.html",
                embedBuilder = { entityEmbed.invoke(this, id) },
            )
        }
    }
}

context(context: WebDiscordContext)
internal suspend fun ApplicationCall.respondPage(
    resource: String,
    embedBuilder: WebPageEmbedBuilder? = null,
) {
    val document = resourceStream(resource)?.bufferedReader()?.use { it.readText() }
    if (document == null) {
        respondText("Not found", status = HttpStatusCode.NotFound)
        return
    }

    respondText(
        text = document.injectPageHead(embedBuilder?.takeIf { isCrawler() }),
        contentType = ContentType.Text.Html,
    )
}

context(context: WebDiscordContext)
internal suspend fun ApplicationCall.respond(path: String) {
    when (val resource = resolveResource(path)) {
        null -> respondPage(resource = "web/not-found.html") {
            notFoundDescription(
                title = "Page Not Found",
                description = "The requested page doesn't exist.",
            )
        }
        is WebResource.Page -> respondPage(resource.path)
        is WebResource.Asset -> respondResource(resource.path)
    }
}

private fun resolveResource(path: String): WebResource? {
    if (path.split('/').any { it == ".." } || '\\' in path) return null
    if (path.endsWith(".html")) return null

    if (path.isEmpty()) return WebResource.Page("web/index.html")

    if (path.substringAfterLast('/').contains('.')) {
        return "web/$path".takeIf(::resourceExists)?.let(WebResource::Asset)
    }

    return listOf("web/$path.html", "web/$path/index.html")
        .firstOrNull(::resourceExists)
        ?.let(WebResource::Page)
}

private sealed interface WebResource {
    val path: String

    data class Page(override val path: String) : WebResource
    data class Asset(override val path: String) : WebResource
}

private fun resourceStream(path: String) = Thread.currentThread().contextClassLoader.getResourceAsStream(path)
private fun resourceExists(path: String) = Thread.currentThread().contextClassLoader.getResource(path) != null

private fun ApplicationCall.isCrawler(): Boolean {
    val userAgent = request.headers[HttpHeaders.UserAgent] ?: return false
    return CRAWLER_USER_AGENT.containsMatchIn(userAgent)
}

private val CRAWLER_USER_AGENT = Regex(
    pattern = "bot|crawler|spider|facebookexternalhit|twitterbot|discordbot|slackbot|telegrambot|linkedinbot|whatsapp",
    option = RegexOption.IGNORE_CASE,
)
