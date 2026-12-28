plugins {
    id("solidservices.android")
    id("solidservices.publication")
    id("org.jetbrains.kotlin.plugin.parcelize")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "The contract between the client library and the app that hosts the Solid services: AIDL and grants."

android {
    // The reason for this module: the Kotlin Multiplatform plugin for Android does not compile AIDL.
    buildFeatures {
        aidl = true
    }

    testOptions {
        unitTests.all {
            it.systemProperty("recordParcels", providers.systemProperty("recordParcels").getOrElse("false"))
        }
    }
}

dependencies {
    // The models that cross the Binder. They are part of the AIDL signatures.
    api(project(":core"))
    api(project(":sharing-model"))
    api(project(":contacts-model"))
    api(project(":tickets-model"))

    testImplementation(project(":testing"))
    testImplementation(libs.jetbrains.kotlinx.serialization.json)
    // The golden parcels fill each model through its primary constructor.
    testImplementation(libs.jetbrains.kotlin.reflect)
}
