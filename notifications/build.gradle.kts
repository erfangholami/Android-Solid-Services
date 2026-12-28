plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "The inbox of a WebID (Linked Data Notifications), and live updates of a resource."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":resources"))

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
