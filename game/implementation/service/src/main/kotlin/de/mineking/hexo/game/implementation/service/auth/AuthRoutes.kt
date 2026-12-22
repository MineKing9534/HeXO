package de.mineking.hexo.game.implementation.service.auth

import de.mineking.hexo.game.implementation.protocol.AccessToken
import de.mineking.hexo.game.implementation.protocol.AuthSessionRefreshRequest
import de.mineking.hexo.game.implementation.protocol.AuthSessionRevokeRequest
import de.mineking.hexo.game.implementation.protocol.RefreshToken
import de.mineking.hexo.server.api.preventCaching
import de.mineking.hexo.utils.types.isSuccess
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondNullable
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

internal fun Route.authRoutes(sessionManager: AuthSessionManager) {
    route("auth") {
        post("refresh") {
            call.preventCaching()

            val request = runCatching { call.receive<AuthSessionRefreshRequest>() }.getOrNull()
            val cookie = call.request.cookies[REFRESH_COOKIE]

            val token = either(request?.refreshToken, cookie?.let { RefreshToken(it) })
                ?: throw AuthenticationFailedException()

            val result = sessionManager.refreshSession(token)
            if (cookie != null && result.isSuccess()) call.setSessionCookies(sessionManager, result.value)

            call.respondNullable(
                status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.Unauthorized,
                message = result.takeIf { request != null || !result.isSuccess() },
            )
        }

        post("revoke") {
            call.preventCaching()

            val request = runCatching { call.receive<AuthSessionRevokeRequest>() }.getOrNull()
            val cookie = call.request.cookies[REFRESH_COOKIE]
                ?.let { RefreshToken(it) }
                ?: call.request.cookies[ACCESS_COOKIE]
                    ?.let { AccessToken(it) }

            val token = either(request?.token, cookie)
                ?: throw AuthenticationFailedException()

            val result = sessionManager.revokeSession(token)
            if (cookie != null) call.clearSessionCookies(sessionManager)

            call.respond(
                status = if (result.isSuccess()) HttpStatusCode.OK else HttpStatusCode.Unauthorized,
                message = result,
            )
        }
    }
}
