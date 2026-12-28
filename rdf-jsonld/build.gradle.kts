plugins {
    id("solidservices.rdf")
    id("solidservices.publication")
}

description = "Reads and writes JSON-LD 1.1 in pure Kotlin."

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":rdf-core"))
            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        // The contract that every format must pass. See RdfFormatContract.
        commonTest {
            kotlin.srcDir(rootProject.file("rdf-core/src/formatContract/kotlin"))
        }
        jvmTest.dependencies {
            implementation(project(":rdf-turtle"))
            // The reference that the differential tests compare this module with. Never a runtime
            // dependency: it does not run on iOS.
            implementation(libs.titanium.json.ld.jre8)
            implementation(libs.glassfish.jakarta.json)
        }
    }
}
