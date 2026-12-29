import net.dv8tion.jda.api.interactions.DiscordLocale

plugins {
    id("kotlin-jvm")
    id("kotlin-antlr")

    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.dtk)
}

dependencies {
    implementation(projects.discord.core)
    implementation(projects.discord.config)
    implementation(projects.discord.emojis)
    implementation(projects.discord.oauth2.service)

    implementation(projects.board)
    implementation(projects.board.binary)
    implementation(projects.board.parse)
    implementation(projects.board.render)

    implementation(projects.game.model)

    implementation(projects.utils.coroutines)
    implementation(projects.utils.types)
    implementation(projects.utils.cache)

    implementation(libs.kotlin.coroutines.core)

    implementation(libs.jda)
    implementation(libs.jda.emoji)

    implementation(libs.kandy)

    implementation(libs.logging)

    runtimeOnly(kotlin("reflect"))
}

discordToolKit {
    extensions()

    core {
        stateReferences = true
    }

    localization {
        locales.addAll(DiscordLocale.ENGLISH_US)
        basePackage = "de.mineking.hexo.discord.bot"
    }
}
