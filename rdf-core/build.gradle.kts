plugins {
    id("solidservices.rdf")
    id("solidservices.publication")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "The model of an RDF quad, and the interface that each RDF syntax implements."

kotlin {
    sourceSets {
        commonMain.dependencies {
            // Only for the @Serializable quad, which crosses the Binder as JSON. This module knows no
            // RDF syntax: a parser or a writer belongs in a module of its own that depends on this one.
            api(libs.jetbrains.kotlinx.serialization.core)
        }
    }
}
