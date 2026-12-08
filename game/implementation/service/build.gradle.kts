plugins {
    id("kotlin-jvm")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

dependencies {
    implementation(projects.game.implementation.protocol)

    implementation(projects.discord.database)
    implementation(projects.database)
    ksp(projects.database.processor)

    implementation(projects.server.api)
    implementation(projects.discord.oauth2.service)
    implementation(projects.utils.socketio.server)

    implementation(projects.utils.coroutines)

    api(libs.jwt)
    implementation(libs.bundles.exposed)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlin.coroutines.test)
    testImplementation(libs.mockk)
}
