plugins {
    id("kotlin-multiplatform")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.atomicfu)

    id("publish")
}

kotlin {
    sourceSets.commonMain {
        dependencies {
            implementation(libs.kotlin.serialization.core)
            implementation(libs.kotlin.coroutines.core)
            implementation(libs.logging)
        }
    }

    sourceSets.jvmMain {
        dependencies {
            runtimeOnly(libs.slf4j.api)
        }
    }
}
