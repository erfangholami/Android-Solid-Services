import org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode

plugins {
    id("solidservices.multiplatform")
}

// The test doubles and checks that more than one module uses, and the checks of the source of all modules.
// Nobody publishes this module, and only tests depend on it.
kotlin {
    explicitApi = ExplicitApiMode.Disabled

    sourceSets {
        commonMain.dependencies {
            api(project(":resources"))
            api(libs.jetbrains.kotlin.test)
        }
    }
}
