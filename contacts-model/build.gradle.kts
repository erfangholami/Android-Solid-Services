plugins {
    id("solidservices.parcelize")
    id("solidservices.publication")
}

description = "The models of contacts, address books and groups, and their RDF (vCard)."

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
