plugins {
    id("solidservices.parcelize")
    id("solidservices.publication")
}

description = "The models of the sharing feature, and their RDF."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}
