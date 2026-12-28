plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "Shares resources with other people, and tells them with a notification."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":sharing-model"))
            api(project(":notifications"))
            api(project(":resources"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
