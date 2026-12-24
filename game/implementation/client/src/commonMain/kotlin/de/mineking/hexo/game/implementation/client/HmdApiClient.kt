package de.mineking.hexo.game.implementation.client

import de.mineking.hexo.game.implementation.client.game.FinishedGameRepositoryImpl
import de.mineking.hexo.game.implementation.client.profile.ProfileRepositoryImpl
import de.mineking.hexo.game.implementation.client.session.SessionRepositoryImpl
import de.mineking.hexo.game.model.formation.FormationRepository
import de.mineking.hexo.game.model.leaderboard.LeaderboardRepository
import de.mineking.hexo.game.model.tournament.TournamentRepository
import de.mineking.hexo.utils.coroutines.createSupervised
import de.mineking.hexo.utils.socketio.client.SocketIOClient
import de.mineking.hexo.utils.socketio.client.serializer
import de.mineking.hexo.utils.types.EntityRequesterFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.plugin
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.cancel
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.SealedClassSerializer
import kotlinx.serialization.json.Json

const val DEFAULT_HMD_PUBLIC_URL = "https://hexo.mineking.dev"
const val DEFAULT_HMD_API_URL = "$DEFAULT_HMD_PUBLIC_URL/api"

private val logger = KotlinLogging.logger {}

internal val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    allowStructuredMapKeys = true
}

data class HmdHttpClient(
    val apiUrl: String,
    val httpClient: HttpClient,
    val enableSocket: Boolean = false,
) : AutoCloseable {
    companion object {
        fun createDefault(
            apiUrl: String = DEFAULT_HMD_API_URL,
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
        ) = HmdHttpClient(
            apiUrl = apiUrl,
            httpClient = httpClient,
        )
    }

    fun withSocket() = copy(enableSocket = true)

    override fun close() {
        httpClient.close()
    }
}

class HmdApiClient(
    internal val client: HmdHttpClient,
    internal val publicUrl: String = DEFAULT_HMD_PUBLIC_URL,
    internal val entityRequesterFactory: EntityRequesterFactory = EntityRequesterFactory.Debouncing(),
    authenticationController: AuthenticationControllerFactory,
    repositoryWrapper: HmdRepositoryWrapper = HmdRepositoryWrapper,
) : HmdRepositoryContainer, AutoCloseable {
    private val socketClients = mutableSetOf<SocketIOClient<*, *>>()
    internal val coroutineScope = client.httpClient.createSupervised(CoroutineExceptionHandler { _, cause ->
        logger.error(cause) { "HMD background task failed" }
    })

    val authenticationController = authenticationController.create(this)
    private val authenticatedHttpClient = client.httpClient.config {}
        .also { authenticatedClient ->
            authenticatedClient.plugin(HttpSend).intercept { request ->
                this@HmdApiClient.authenticationController.run { request.configure() }
                execute(request)
            }
        }

    internal suspend fun prepareSocketAuthentication() {
        val _ = runCatching { authenticationController.refresh() }
    }

    internal suspend fun doRequest(path: String, builder: suspend HttpRequestBuilder.() -> Unit = {}) =
        client.httpClient.request("${client.apiUrl.trimEnd('/')}$path") { builder() }

    internal suspend fun request(path: String, builder: HttpRequestBuilder.() -> Unit = {}): HttpResponse {
        suspend fun doRequest() = authenticatedHttpClient.request("${client.apiUrl.trimEnd('/')}$path") {
            builder()
        }

        val firstTryResponse = doRequest()
        if (!firstTryResponse.status.isAuthenticationError()) return firstTryResponse

        val shouldRetry = authenticationController.refresh()
        if (!shouldRetry) throw AuthenticationException()

        val secondTryResponse = doRequest()
        if (secondTryResponse.status.isAuthenticationError()) throw AuthenticationException()

        return secondTryResponse
    }

    internal val profileRepositoryImpl = ProfileRepositoryImpl(this)

    override val formationRepository = repositoryWrapper.run { FormationRepository.wrap() }
    override val finishedGameRepository = repositoryWrapper.run { FinishedGameRepositoryImpl(this@HmdApiClient).wrap() }
    override val leaderboardRepository = repositoryWrapper.run { LeaderboardRepository.wrap() }
    override val profileRepository = repositoryWrapper.run { profileRepositoryImpl.wrap() }
    override val sessionRepository = repositoryWrapper.run { SessionRepositoryImpl(this@HmdApiClient).wrap() }
    override val tournamentRepository = repositoryWrapper.run { TournamentRepository.wrap() }

    @OptIn(InternalSerializationApi::class)
    internal inline fun <reified Incoming : Any, reified Outgoing : Any> createSocketClient(
        path: String,
        format: Json = json,
    ) = createSocketClient<Incoming, Outgoing>(
        incomingSerializer = format.serializersModule.serializer(Incoming::class) as SealedClassSerializer<Incoming>,
        path = path,
        format = format,
    )

    @OptIn(InternalSerializationApi::class)
    private fun <Incoming : Any, Outgoing : Any> createSocketClient(
        incomingSerializer: SealedClassSerializer<Incoming>,
        path: String,
        format: Json,
    ): SocketIOClient<Incoming, Outgoing>? {
        if (!client.enableSocket) return null

        val client = SocketIOClient<Incoming, Outgoing>(
            incomingSerializer = incomingSerializer,
            client = authenticatedHttpClient,
            url = Url("${client.apiUrl.trimEnd('/')}$path"),
            format = format,
        )

        socketClients += client

        return client
    }

    override fun close() {
        coroutineScope.cancel()
        socketClients.forEach { it.disconnect() }
        authenticatedHttpClient.close()
        client.close()
    }
}

internal fun HttpStatusCode.isAuthenticationError() = this == HttpStatusCode.Forbidden || this == HttpStatusCode.Unauthorized

internal expect val HEXO_USER_AGENT: String?

internal fun HttpRequestBuilder.appendPathSegments(vararg components: String) = url {
    appendPathSegments(components = components, encodeSlash = true)
}
