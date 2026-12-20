plugins {
    id("kotlin-multiplatform")
    id("publish")
}

kotlin {
    sourceSets.commonMain {
        dependencies {
            implementation(projects.utils.types)

            implementation(libs.kotlin.coroutines.core)

            implementation(libs.logging)
        }
    }

    sourceSets.commonTest {
        dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlin.coroutines.test)
        }
    }
}
