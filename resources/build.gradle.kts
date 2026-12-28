plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
}

description = "Reads and writes the resources of a pod, with access control (WAC and ACP) and type indexes."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":http"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
