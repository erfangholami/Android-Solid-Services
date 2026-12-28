plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "Reads and writes the tickets and passes of a pod."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":tickets-model"))
            api(project(":datamodule"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
