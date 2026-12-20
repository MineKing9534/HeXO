package de.mineking.hexo.hds.implementation

import de.mineking.hexo.game.model.RepositoryContainer
import de.mineking.hexo.game.model.RepositoryWrapper
import de.mineking.hexo.hds.implementation.formation.FormationRepositoryImpl
import de.mineking.hexo.hds.implementation.game.FinishedGameRepositoryImpl
import de.mineking.hexo.hds.implementation.leaderboard.LeaderboardRepositoryImpl
import de.mineking.hexo.hds.implementation.profile.ProfileRepositoryImpl
import de.mineking.hexo.hds.implementation.session.SessionRepositoryImpl
import de.mineking.hexo.hds.implementation.socket.HdsSocketClient
import de.mineking.hexo.hds.implementation.socket.HdsSocketOptions
import de.mineking.hexo.hds.implementation.socket.createHdsSocket
import de.mineking.hexo.hds.implementation.tournament.TournamentRepositoryImpl
import de.mineking.hexo.utils.coroutines.createSupervised
import de.mineking.hexo.utils.socketio.client.connectAwait
import de.mineking.hexo.utils.types.EntityRequestException
import de.mineking.hexo.utils.types.EntityRequesterFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json

const val DEFAULT_HDS_PUBLIC_URL = "https://hexo.did.science"
const val DEFAULT_HDS_API_URL = "$DEFAULT_HDS_PUBLIC_URL/api"

private val logger = KotlinLogging.logger {}

internal val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

data class HdsHttpClient(
    val apiUrl: String,
    val httpClient: HttpClient,
    val socketClient: HdsSocketClient? = null,
) : AutoCloseable {
    companion object {
        fun createDefault(
            apiUrl: String = DEFAULT_HDS_API_URL,
            httpClient: HttpClient = HttpClient {
                install(ContentNegotiation) {
                    json(json)
                }

                install(WebSockets) {
                    contentConverter = KotlinxWebsocketSerializationConverter(json)
                }

                defaultRequest {
                    contentType(ContentType.Application.Json)
                    header(HttpHeaders.UserAgent, HEXO_USER_AGENT)
                }
            },
        ) = HdsHttpClient(
            apiUrl = apiUrl,
            httpClient = httpClient,
        )
    }

    fun withSocket(
        options: HdsSocketOptions = HdsSocketOptions.createDefault(apiUrl.trimEnd('/').removeSuffix("/api")),
    ) = copy(socketClient = createHdsSocket(httpClient, options))

    suspend fun awaitSocketClient(): HdsSocketClient = checkNotNull(socketClient).also {
        it.connectAwait()
        it.awaitInitialized()
    }

    override fun close() {
        socketClient?.disconnect()
        httpClient.close()
    }
}

class HdsApiClient(
    internal val client: HdsHttpClient,
    internal val publicUrl: String = DEFAULT_HDS_PUBLIC_URL,
    internal val entityRequesterFactory: EntityRequesterFactory = EntityRequesterFactory.Debouncing(),
    repositoryWrapper: RepositoryWrapper = RepositoryWrapper,
) : RepositoryContainer, AutoCloseable {
    init {
        require(client.socketClient?.connectionStarted != true) {
            "The socket must not start connecting before repository listeners are registered"
        }
    }

    internal val coroutineScope = client.httpClient.createSupervised(CoroutineExceptionHandler { _, cause ->
        logger.error(cause) { "HDS background task failed" }
    })

    internal suspend fun request(path: String, builder: HttpRequestBuilder.() -> Unit = {}): HttpResponse =
        client.httpClient.request("${client.apiUrl.trimEnd('/')}$path", builder)

    override val formationRepository = repositoryWrapper.run { FormationRepositoryImpl(this@HdsApiClient).wrap() }
    override val finishedGameRepository = repositoryWrapper.run { FinishedGameRepositoryImpl(this@HdsApiClient).wrap() }
    override val leaderboardRepository = repositoryWrapper.run { LeaderboardRepositoryImpl(this@HdsApiClient).wrap() }
    override val profileRepository = repositoryWrapper.run { ProfileRepositoryImpl(this@HdsApiClient).wrap() }
    override val sessionRepository = repositoryWrapper.run { SessionRepositoryImpl(this@HdsApiClient).wrap() }
    override val tournamentRepository = repositoryWrapper.run { TournamentRepositoryImpl(this@HdsApiClient).wrap() }

    override fun close() {
        coroutineScope.cancel()
        client.close()
    }
}

internal suspend inline fun <reified D, T> HttpResponse.parseBodyOrNull(parse: (D) -> T) = when {
    status.isSuccess() -> parse(body())
    status == HttpStatusCode.NotFound -> null
    else -> throw EntityRequestException(bodyAsText())
}

internal expect val HEXO_USER_AGENT: String?

internal fun HttpRequestBuilder.appendPathSegments(vararg components: String) = url {
    appendPathSegments(components = components, encodeSlash = true)
}
