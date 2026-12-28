plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "The HTTP client of Solid Services: DPoP, redirects, streams and WebSockets."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            // The functions of a session suspend, and its state is a Flow.
            api(libs.jetbrains.kotlinx.coroutines.core)

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            // Not part of the public API: only OkHttpEngine.kt uses it.
            implementation(libs.okhttp)
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.okhttp.mockwebserver)
        }
    }
}
