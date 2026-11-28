@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.game.implementation.service.auth

import de.mineking.hexo.game.implementation.protocol.AccessToken
import de.mineking.hexo.game.implementation.protocol.AuthSession
import de.mineking.hexo.game.implementation.service.moduleKey
import de.mineking.hexo.server.api.HttpResponseException
import de.mineking.hexo.utils.types.orThrow
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.util.AttributeKey
import io.ktor.util.date.GMTDate

internal const val ACCESS_COOKIE = "__Secure-hexo_access"
internal const val REFRESH_COOKIE = "__Secure-hexo_refresh"
private const val CLIENT_ID_COOKIE = "client_id"
private val userKey = AttributeKey<User>("SessionUser")

class AuthenticationFailedException(status: HttpStatusCode = HttpStatusCode.Unauthorized) : HttpResponseException(status, null)

internal fun <T : Any> either(first: T?, second: T?) = when {
    first == null && second == null -> null
    first != null && second != null -> throw AuthenticationFailedException()
    first != null -> first
    second != null -> second
    else -> error("")
}

private fun ApplicationCall.clientId(): ClientId {
    return request.cookies[CLIENT_ID_COOKIE]
        ?.let { ClientId(it) }
        ?: ClientId.generate().also {
            response.cookies.append(
                Cookie(
                    name = CLIENT_ID_COOKIE,
                    value = it.value,
                    path = attributes[moduleKey].authSessionManager.cookiePath,
                    secure = true,
                    httpOnly = true,
                    extensions = mapOf("SameSite" to "Strict"),
                ),
            )
        }
}

private fun ApplicationCall.accessToken(): AccessToken? {
    val header = request.headers[HttpHeaders.Authorization]
    val cookie = request.cookies[ACCESS_COOKIE]

    return either(header, cookie)?.let { AccessToken(it) }
}

private suspend fun ApplicationCall.user0(): User {
    attributes.getOrNull(userKey)?.let { return it }
    val manager = attributes[moduleKey].authSessionManager
    val clientId = clientId()
    val user = when (val token = accessToken()) {
        null -> User.Anonymous(clientId)
        else -> User.Authenticated(clientId, manager.validateSession(token).orThrow { AuthenticationFailedException() })
    }

    attributes.put(userKey, user)
    return user
}

internal suspend inline fun <reified T : User> ApplicationCall.user() = user0() as? T
    ?: throw AuthenticationFailedException(HttpStatusCode.Forbidden)

internal fun ApplicationCall.setSessionCookies(sessionManager: AuthSessionManager, session: AuthSession) {
    response.cookies.append(
        Cookie(
            name = ACCESS_COOKIE,
            value = session.accessToken.value,
            path = sessionManager.cookiePath,
            secure = true,
            httpOnly = true,
            maxAge = sessionManager.accessTokenTtl.inWholeSeconds.toInt(),
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )

    response.cookies.append(
        Cookie(
            name = REFRESH_COOKIE,
            value = session.refreshToken.value,
            path = sessionManager.refreshCookiePath,
            secure = true,
            httpOnly = true,
            maxAge = sessionManager.refreshTokenTtl.inWholeSeconds.toInt(),
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
}

internal fun ApplicationCall.clearSessionCookies(sessionManager: AuthSessionManager) {
    response.cookies.append(
        Cookie(
            name = ACCESS_COOKIE,
            value = "",
            path = sessionManager.cookiePath,
            secure = true,
            httpOnly = true,
            maxAge = 0,
            expires = GMTDate.START,
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
    response.cookies.append(
        Cookie(
            name = REFRESH_COOKIE,
            value = "",
            path = sessionManager.refreshCookiePath,
            secure = true,
            httpOnly = true,
            maxAge = 0,
            expires = GMTDate.START,
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
}
