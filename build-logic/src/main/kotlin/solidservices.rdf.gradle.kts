// A module for an RDF syntax. It has no Android code, thus it also runs on each JVM.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("solidservices.base")
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    explicitApi()
    jvmToolchain(Library.JAVA)

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            moduleName.set("solidservices-${project.name}")
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies {
            implementation(catalog.library("jetbrains-kotlin-test"))
        }
    }
}

// `./gradlew test` would skip this module without a word: its test task has another name.
tasks.register("test") {
    description = "Runs the unit tests on the JVM."
    group = "verification"
    dependsOn("jvmTest")
}

pluginManager.withPlugin("com.vanniktech.maven.publish") {
    extensions.configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        configure(
            com.vanniktech.maven.publish.KotlinMultiplatform(
                javadocJar = com.vanniktech.maven.publish.JavadocJar.Empty(),
                sourcesJar = com.vanniktech.maven.publish.SourcesJar.Sources(),
            ),
        )
    }
}
