plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "Reads and writes the address books, contacts and groups of a pod."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":contacts-model"))
            api(project(":datamodule"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
