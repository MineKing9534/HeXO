plugins {
    id("kotlin-jvm")
    alias(libs.plugins.dtk)
}

dependencies {
    implementation(projects.board)
    implementation(projects.game.model)

    implementation(libs.jda)
}

discordToolKit {
    extensions()
}

val emojiGenerator = sourceSets.create("emojiGenerator")
dependencies {
    add(emojiGenerator.implementationConfigurationName, projects.board)
    add(emojiGenerator.implementationConfigurationName, projects.board.parse)
    add(emojiGenerator.implementationConfigurationName, projects.board.render)
    add(emojiGenerator.implementationConfigurationName, libs.kotlin.poet)
}

val generatedEmojiKotlin = layout.buildDirectory.dir("generated/themeEmojis/kotlin")
val generatedEmojiResources = layout.buildDirectory.dir("generated/themeEmojis/resources")
val generateThemeEmojis = tasks.register<JavaExec>("generateThemeEmojis") {
    group = "build"
    description = "Generates Discord theme emoji images and their enum."
    classpath = emojiGenerator.runtimeClasspath
    mainClass.set("de.mineking.hexo.discord.emojis.generator.GenerateThemeEmojisKt")

    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(CommonConfig.JAVA_VERSION))
    })
    systemProperty("java.awt.headless", "true")
    inputs.files(emojiGenerator.runtimeClasspath)
        .withPropertyName("generatorClasspath")
        .withNormalizer(ClasspathNormalizer::class)

    outputs.dir(generatedEmojiKotlin).withPropertyName("kotlinSources")
    outputs.dir(generatedEmojiResources).withPropertyName("resources")

    args(
        generatedEmojiKotlin.get().asFile.absolutePath,
        generatedEmojiResources.get().asFile.absolutePath,
    )
}

kotlin {
    sourceSets.main {
        kotlin.srcDir(files(generatedEmojiKotlin).builtBy(generateThemeEmojis))
        resources.srcDir(files(generatedEmojiResources).builtBy(generateThemeEmojis))
    }
}

tasks.named("compileKotlin") { dependsOn(generateThemeEmojis) }
tasks.named("processResources") { dependsOn(generateThemeEmojis) }
