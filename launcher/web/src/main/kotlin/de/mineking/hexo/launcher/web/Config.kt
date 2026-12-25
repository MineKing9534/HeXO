package de.mineking.hexo.launcher.web

import kotlinx.serialization.Serializable

@Serializable
data class WebApplicationConfig(
    val server: ServerConfig,
    val bot: DiscordBotConfig,
)

@Serializable
data class ServerConfig(val port: Int)

@Serializable
data class DiscordBotConfig(val token: String)
