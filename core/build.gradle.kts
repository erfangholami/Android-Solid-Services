plugins {
    id("solidservices.parcelize")
    id("solidservices.publication")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "The types that all modules use: resources, results, errors, access modes, vocabularies and RDF."

kotlin {
    sourceSets {
        commonMain.dependencies {
            // The interface for RDF is part of the public API: an app can install a format of its own. The
            // two implementations are only the defaults that rdf/SolidRdf.kt puts in place.
            api(project(":rdf-core"))
            implementation(project(":rdf-turtle"))
            implementation(project(":rdf-jsonld"))

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(project(":testing"))
        }
    }
}

// ConstructorFactoryTest compares the rules for R8 with the constructors that the library looks up.
tasks.withType<Test>().configureEach {
    inputs.file("consumer-rules.pro").withPropertyName("rulesForR8").withPathSensitivity(PathSensitivity.RELATIVE)
}
