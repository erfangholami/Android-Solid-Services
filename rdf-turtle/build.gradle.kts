plugins {
    id("solidservices.rdf")
    id("solidservices.publication")
}

description = "Reads and writes Turtle, N-Triples and N-Quads in pure Kotlin."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":rdf-core"))
        }
        // The contract that every format must pass. See RdfFormatContract.
        commonTest {
            kotlin.srcDir(rootProject.file("rdf-core/src/formatContract/kotlin"))
        }
    }
}
