package de.mineking.hexo.launcher.web.routes

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.model.game.FinishedGameRepository
import de.mineking.hexo.game.model.game.GameDetailsSnapshot
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.profile.DEFAULT_PROFILE_AVATAR_URL
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionRepository
import de.mineking.hexo.launcher.web.web.BuildConfig
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLQueryComponent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import javax.imageio.ImageIO

internal fun Route.embedThumbnailRoutes(
    gameRepository: FinishedGameRepository,
    sessionRepository: SessionRepository,
) {
    route("embed-thumbnails") {
        fun thumbnailRoute(type: String, retrieve: suspend (String) -> Result<GameDetailsSnapshot, *>) {
            get("$type/{id}") {
                val id = call.parameters.getOrFail("id")
                val game = retrieve(id)
                if (!game.isSuccess()) {
                    call.respond(HttpStatusCode.NotFound)
                    return@get
                }

                call.respondAvatarThumbnail(
                    game.value.players.sortedBy { it.color != CellOwner.X }.map { it.profile.avatarUrl },
                )
            }
        }

        thumbnailRoute("games") { gameRepository.getGame(GameId(it)) }
        thumbnailRoute("sessions") { sessionRepository.getSession(SessionId(it)) }
    }
}

internal fun embedThumbnailUrl(type: String, id: String): String {
    val baseUrl = BuildConfig.HMD_API_URL.trimEnd('/').removeSuffix("/api")
    return "$baseUrl/embed-thumbnails/$type/${id.encodeURLQueryComponent()}"
}

private suspend fun ApplicationCall.respondAvatarThumbnail(avatarUrls: List<String?>) {
    val bytes = try {
        withContext(Dispatchers.IO) { AvatarThumbnailRenderer.render(avatarUrls) }
    } catch (_: IOException) {
        respond(HttpStatusCode.BadGateway)
        return
    }

    response.headers.append(HttpHeaders.CacheControl, "public, max-age=300")
    respondBytes(ContentType.Image.PNG) { bytes }
}

@Suppress("MagicNumber")
private object AvatarThumbnailRenderer {
    private val logger = KotlinLogging.logger {}
    private const val IMAGE_SIZE = 512

    fun render(avatarUrls: List<String?>): ByteArray {
        val avatars = avatarUrls.map { loadAvatar(it) }
        val image = BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()

        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)

            when (avatars.size) {
                0 -> drawMatchup(graphics, null, null)
                1 -> drawMatchup(graphics, avatars[0], null)
                2 -> drawMatchup(graphics, avatars[0], avatars[1])
            }
        } finally {
            graphics.dispose()
        }

        val output = ByteArrayOutputStream()
        ImageIO.write(image, "png", output)
        return output.toByteArray()
    }

    private fun drawAvatar(graphics: Graphics2D, avatar: BufferedImage, x: Int, y: Int, size: Int) {
        val previousClip = graphics.clip
        graphics.clip = Ellipse2D.Double(x.toDouble(), y.toDouble(), size.toDouble(), size.toDouble())
        graphics.drawImage(avatar, x, y, size, size, null)
        graphics.clip = previousClip
    }

    private fun drawMatchup(graphics: Graphics2D, first: BufferedImage?, second: BufferedImage?) {
        val center = IMAGE_SIZE / 2
        val avatarSize = 172
        val centers = listOf(130 to center - 48, IMAGE_SIZE - 130 to center + 48)
        val avatars = listOf(first, second)
        val ringColors = if (first == null || second == null) {
            List(2) { Color(145, 169, 190, 220) }
        } else {
            listOf(Color(255, 196, 61), Color(83, 188, 232))
        }

        avatars.forEachIndexed { index, avatar ->
            val (centerX, centerY) = centers[index]
            graphics.color = ringColors[index]
            graphics.stroke = BasicStroke(7f)
            graphics.drawOval(centerX - 104, centerY - 104, 208, 208)

            if (avatar != null) {
                drawAvatar(graphics, avatar, centerX - avatarSize / 2, centerY - avatarSize / 2, avatarSize)
            } else {
                drawCenteredText(graphics, "?", centerX, centerY, 92, Color(205, 216, 226))
            }
        }

        graphics.color = Color(24, 34, 46, 245)
        graphics.fillRoundRect(214, center - 27, 84, 54, 18, 18)
        graphics.color = Color(146, 166, 184)
        graphics.stroke = BasicStroke(3f)
        graphics.drawRoundRect(214, center - 27, 84, 54, 18, 18)
        drawCenteredText(graphics, "VS", IMAGE_SIZE / 2, center, 30, Color(241, 245, 248))
    }

    private fun drawCenteredText(
        graphics: Graphics2D,
        text: String,
        centerX: Int,
        centerY: Int,
        size: Int,
        color: Color,
    ) {
        graphics.font = Font(Font.SANS_SERIF, Font.BOLD, size)
        graphics.color = color
        val metrics = graphics.fontMetrics
        val x = centerX - metrics.stringWidth(text) / 2
        val baseline = centerY + (metrics.ascent - metrics.descent) / 2
        graphics.drawString(text, x, baseline)
    }

    private fun loadAvatar(avatarUrl: String?): BufferedImage {
        return listOfNotNull(avatarUrl, DEFAULT_PROFILE_AVATAR_URL)
            .firstNotNullOfOrNull { readAvatar(it) }
            ?: throw IOException("Could not load a profile avatar")
    }

    @Suppress("TooGenericExceptionCaught")
    private fun readAvatar(source: String): BufferedImage? {
        val uri = URI(source)
        val path = uri.path?.takeIf { it.isNotEmpty() } ?: return null

        val lastSlash = path.lastIndexOf('/')
        val lastDot = path.lastIndexOf('.')

        val pngPath = if (lastDot > lastSlash) {
            "${path.substring(0, lastDot)}.png"
        } else {
            "$path.png"
        }

        val imageUri = URI(uri.scheme, uri.userInfo, uri.host, uri.port, pngPath, uri.query, uri.fragment)
        return try {
            ImageIO.read(imageUri.toURL())
        } catch (e: Exception) {
            logger.warn(e) { "Failed to download avatar" }
            null
        }
    }
}
