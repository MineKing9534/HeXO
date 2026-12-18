plugins {
    id("kotlin-multiplatform")
    alias(libs.plugins.kotlin.serialization)

    id("publish")
}

kotlin {
    sourceSets.commonMain {
        dependencies {
            implementation(projects.board)
            implementation(projects.utils.cache)

            implementation(libs.kotlin.coroutines.core)
            implementation(libs.kotlin.serialization.core)

            implementation(libs.okio)
            implementation(libs.svg)
        }
    }

    sourceSets.commonTest {
        dependencies {
            implementation(projects.board.parse)
            implementation(libs.kotlin.coroutines.test)
        }
    }
}
