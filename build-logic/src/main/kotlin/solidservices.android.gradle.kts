// A module that only Android can use.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("solidservices.base")
    id("com.android.library")
}

android {
    namespace = modulePackage
    compileSdk = Library.COMPILE_SDK

    defaultConfig {
        minSdk = Library.MIN_SDK
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    explicitApi()
    jvmToolchain(Library.JAVA)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        moduleName.set("solidservices-${project.name}")
        optIn.add(Library.INTERNAL_API)
    }
}

dependencies {
    testImplementation(catalog.library("jetbrains-kotlin-test-junit"))
    testImplementation(catalog.library("junit"))
    testImplementation(catalog.library("robolectric"))
}

pluginManager.withPlugin("com.vanniktech.maven.publish") {
    extensions.configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        configure(
            com.vanniktech.maven.publish.AndroidSingleVariantLibrary(
                javadocJar = com.vanniktech.maven.publish.JavadocJar.Empty(),
                sourcesJar = com.vanniktech.maven.publish.SourcesJar.Sources(),
                variant = "release",
            ),
        )
    }
}
