// A module for Android and iOS.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("solidservices.base")
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    // The multiplatform plugin of Android has no lint report of its own.
    id("com.android.lint")
}

kotlin {
    explicitApi()
    jvmToolchain(Library.JAVA)

    android {
        namespace = modulePackage
        compileSdk = Library.COMPILE_SDK
        minSdk = Library.MIN_SDK

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // An app has the libraries of many people. This name is in each of their files.
            moduleName.set("solidservices-${project.name}")
        }
        withHostTest {
            isReturnDefaultValues = true
            // A module whose tests start an activity has a manifest for them, and needs the resources.
            isIncludeAndroidResources = file("src/androidHostTest/AndroidManifest.xml").exists()
        }
        lint {
            abortOnError = true
        }
        val rules = file("consumer-rules.pro")
        if (rules.exists()) {
            optimization {
                consumerKeepRules.apply {
                    publish = true
                    file(rules)
                }
            }
        }
    }
    iosArm64()
    iosSimulatorArm64()

    compilerOptions {
        optIn.add(Library.INTERNAL_API)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonTest.dependencies {
            implementation(catalog.library("jetbrains-kotlin-test"))
            implementation(catalog.library("jetbrains-kotlinx-coroutines-test"))
        }
        getByName("androidHostTest").dependencies {
            implementation(catalog.library("junit"))
            implementation(catalog.library("robolectric"))
        }
    }
}

// `./gradlew test` would skip this module without a word: its test task has another name.
tasks.register("test") {
    description = "Runs the unit tests on the JVM."
    group = "verification"
    dependsOn("testAndroidHostTest")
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
