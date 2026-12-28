plugins {
    id("solidservices.parcelize")
    id("solidservices.publication")
}

description = "The models of tickets and passes, and their RDF (schema.org)."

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
