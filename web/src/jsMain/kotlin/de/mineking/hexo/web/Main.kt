package de.mineking.hexo.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.varabyte.kobweb.core.App
import com.varabyte.kobweb.core.AppGlobals
import com.varabyte.kobweb.core.init.InitKobweb
import com.varabyte.kobweb.core.init.InitKobwebContext
import com.varabyte.kobweb.core.isExporting
import de.mineking.hexo.discord.oauth2.client.DiscordOAuth2ApiClient
import de.mineking.hexo.game.implementation.client.AuthenticationController
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.DEFAULT_HMD_PUBLIC_URL
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.implementation.client.HmdRepositoryContainer
import de.mineking.hexo.game.model.RepositoryContainer
import de.mineking.hexo.game.model.plus
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.HdsHttpClient
import de.mineking.hexo.web.audio.SoundPlayer
import de.mineking.hexo.web.components.ToasterProvider
import de.mineking.hexo.web.pages.NotFoundPage
import de.mineking.hexo.web.pages.initNotFoundPage
import de.mineking.hexo.web.pages.watchparty.WatchPartyController
import de.mineking.hexo.web.settings.SettingsControllerProvider
import de.mineking.hexo.web.web.BuildConfig
import kotlinx.browser.localStorage
import org.jetbrains.compose.web.dom.Main

private val LocalEffectiveRepositories = staticCompositionLocalOf<RepositoryContainer?> { null }
private val LocalHmdApiRepositories = staticCompositionLocalOf<HmdRepositoryContainer?> { null }
private val LocalHdsApiRepositories = staticCompositionLocalOf<HdsApiClient?> { null }
private val LocalAuthenticationController = staticCompositionLocalOf<AuthenticationController?> { null }
private val LocalDiscordOAuth2Client = staticCompositionLocalOf<DiscordOAuth2ApiClient> { error("DiscordOAuth2Client not initialized!") }
private val LocalSoundPlayer = staticCompositionLocalOf<SoundPlayer> { error("SoundPlayer not initialized!") }
private val LocalWatchPartyController = staticCompositionLocalOf<WatchPartyController> { error("WatchPartyController not initialized!") }

@Composable
fun rememberEffectiveRepositories() = LocalEffectiveRepositories.current

@Composable
fun rememberHmdRepositories() = LocalHmdApiRepositories.current

@Composable
fun rememberHdsRepositories() = LocalHdsApiRepositories.current

@Composable
fun rememberAuthenticationController() = LocalAuthenticationController.current

@Composable
fun rememberDiscordOAuth2Client() = LocalDiscordOAuth2Client.current

@Composable
fun rememberSoundPlayer() = LocalSoundPlayer.current

@Composable
fun rememberWatchPartyController() = LocalWatchPartyController.current

@Composable
private fun rememberSharedHdsApiClient(): HdsApiClient? {
    if (AppGlobals.isExporting) return null
    val apiUrl = BuildConfig.HDS_API_URL

    val client = remember { HdsApiClient(HdsHttpClient.createDefault(apiUrl).withSocket()) }
    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    return client
}

@Composable
private fun rememberSharedHmdApiClient(): HmdApiClient? {
    if (AppGlobals.isExporting) return null
    val apiUrl = BuildConfig.HMD_API_URL

    val client = remember {
        HmdApiClient(
            client = HmdHttpClient.createDefault(apiUrl).withSocket(),
            publicUrl = DEFAULT_HMD_PUBLIC_URL,
            authenticationController = AuthenticationControllerFactory.Cookie,
        )
    }

    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    return client
}

@Composable
private fun rememberSharedDiscordOAuth2Client(): DiscordOAuth2ApiClient {
    val client = remember { DiscordOAuth2ApiClient(apiUrl = BuildConfig.HMD_API_URL) }
    DisposableEffect(client) {
        onDispose { client.close() }
    }

    return client
}

@App
@Composable
fun App(content: @Composable () -> Unit) {
    SettingsControllerProvider(localStorage) { settingsController ->
        val hdsApiClient = rememberSharedHdsApiClient()
        val hmdApiClient = rememberSharedHmdApiClient()
        val discordOAuth2Client = rememberSharedDiscordOAuth2Client()
        val soundPlayer = remember(settingsController) { SoundPlayer(settingsController) }
        val watchPartyController = remember { WatchPartyController(BuildConfig.HMD_API_URL, settingsController) }
        val effectiveRepositories = remember(hdsApiClient, hmdApiClient) {
            (hdsApiClient ?: RepositoryContainer) + (hmdApiClient ?: RepositoryContainer)
        }

        CompositionLocalProvider(
            LocalEffectiveRepositories provides effectiveRepositories,
            LocalHmdApiRepositories provides hmdApiClient,
            LocalHdsApiRepositories provides hdsApiClient,
            LocalAuthenticationController provides hmdApiClient?.authenticationController,
            LocalDiscordOAuth2Client provides discordOAuth2Client,
            LocalSoundPlayer provides soundPlayer,
            LocalWatchPartyController provides watchPartyController,
        ) {
            ToasterProvider {
                Main({ classes("hexo-app-background", "h-dvh", "w-screen", "overflow-hidden", "font-sans", "text-slate-100") }) {
                    content()
                }
            }
        }
    }
}

@InitKobweb
fun configure(ctx: InitKobwebContext) {
    ctx.router.setErrorPage(
        layoutId = "de.mineking.hexo.web.layout.AppLayout",
        initRouteMethod = ::initNotFoundPage,
        pageMethod = { NotFoundPage() },
    )
}
