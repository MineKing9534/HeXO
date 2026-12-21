package de.mineking.hexo.launcher.discord

import de.mineking.hexo.board.render.image.ErrorMessage
import de.mineking.hexo.discord.bot.DiscordLocalization
import de.mineking.hexo.discord.bot.HeXODiscordBot
import de.mineking.hexo.discord.bot.config.UserThemeRepositoryImpl
import de.mineking.hexo.discord.bot.outputBoardAttachment
import de.mineking.hexo.discord.bot.utils.ImageSizeLimits
import de.mineking.hexo.discord.bot.utils.RenderLocalization
import de.mineking.hexo.discord.linkedroles.LinkedRolesUpdateService
import de.mineking.hexo.discord.linkedroles.installLinkedRoleMetadata
import de.mineking.hexo.discord.linkedroles.syncLinkedRolesData
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.model.plus
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.HdsHttpClient
import de.mineking.hexo.launcher.CachingRepositoryWrapper
import de.mineking.hexo.launcher.HmdCachingRepositoryWrapper
import de.mineking.hexo.launcher.createBoardParser
import de.mineking.hexo.launcher.createBoardRenderer
import de.mineking.hexo.launcher.createDatabase
import de.mineking.hexo.launcher.createOAuth2Dependencies
import de.mineking.hexo.launcher.formatBytes
import de.mineking.hexo.launcher.loadConfig
import de.mineking.hexo.launcher.shutdownHook
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}

suspend fun main() = coroutineScope {
    val config = loadConfig<BotApplicationConfig>()
    val hds = HdsApiClient(
        client = HdsHttpClient.createDefault(),
        repositoryWrapper = CachingRepositoryWrapper,
    )

    val hmd = HmdApiClient(
        client = HmdHttpClient.createDefault(),
        repositoryWrapper = HmdCachingRepositoryWrapper,
        authenticationController = AuthenticationControllerFactory.None,
    )

    val repositories = hmd + hds

    val database = config.database.createDatabase()
    val oauth2 = createOAuth2Dependencies(config.oauth2, config.server?.webUrl, database)

    val userThemes = database?.let { UserThemeRepositoryImpl(it) }

    val linkedRoles = if (database != null && oauth2 != null) {
        LinkedRolesUpdateService(
            discordUserAuthenticationRepository = oauth2.tokenRepository,
            discordOAuth2Client = oauth2.client,
            profileRepository = hds.profileRepository, // HMD doesn't support rating yet
        )
    } else {
        null
    }

    val parser = createBoardParser(hmd, hds)
    val renderer = createBoardRenderer()

    val bot = HeXODiscordBot(
        coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob() + CoroutineExceptionHandler { _, throwable ->
            logger.error(throwable) { "Unexpected error" }
        }),
        repositories = repositories,
        discordUserAuthenticationRepository = oauth2?.tokenRepository,
        userThemeRepository = userThemes,
        notationParser = parser,
        boardRenderer = renderer.outputBoardAttachment("png"),
        publicUrl = config.server?.webUrl,
        token = config.bot.token,
    )

    if (linkedRoles != null) bot.jda.installLinkedRoleMetadata()

    val linkedRolesSynchronization = if (linkedRoles != null && oauth2 != null && database != null) {
        launch {
            linkedRoles.syncLinkedRolesData(
                oAuth2TokenRepository = oauth2.tokenRepository,
                finishedGameRepository = hds.finishedGameRepository,
                listener = database,
            )
        }
    } else {
        null
    }

    printBanner()

    shutdownHook {
        linkedRolesSynchronization?.cancelAndJoin()
        bot.shutdown()
        hds.close()
        oauth2?.close()
        database?.close()
    }
}

private fun createBoardRenderer() = createBoardRenderer { error ->
    val context = currentCoroutineContext()[DiscordLocalization] ?: throw error
    val localization = context.translationManager.bind<RenderLocalization>(context.locale).imageTooLarge()

    ErrorMessage(
        title = localization.title(),
        details = localization.description(
            ImageSizeLimits(
                required = error.requiredBytes.formatBytes(),
                limit = error.limitBytes.formatBytes(),
            ),
        ),
    )
}

private fun printBanner() {
    println("""
     _    _     __   ______        _____  _                       _          ___  
    | |  | |    \ \ / / __ \      |  __ \(_)                     | |        |__ \ 
    | |__| | ___ \ V / |  | | ___ | |  | |_ ___  ___ ___  _ __ __| |   __   __ ) |
    |  __  |/ _ \ > <| |  | ||___|| |  | | / __|/ __/ _ \| '__/ _` |   \ \ / // / 
    | |  | |  __// . \ |__| |     | |__| | \__ \ (_| (_) | | | (_| |    \ V // /_ 
    |_|  |_|\___/_/ \_\____/      |_____/|_|___/\___\___/|_|  \__,_|     \_/|____|
    """)
}
