plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "The engine for a kind of data that has its own container, index and attachments."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":resources"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
