plugins {
    id("solidservices.android")
    id("solidservices.publication")
}

description = "What an app needs to host the Solid services for other apps: binders, grants and consent."

dependencies {
    // The host has the sessions and talks to the pod. It gives the managers to the binders itself, thus
    // their types are part of the public API.
    api(project(":auth"))
    api(project(":resources"))
    api(project(":sharing"))
    api(project(":contacts"))
    api(project(":tickets"))
    api(project(":ipc"))

    // The binders ask the engine whether a contact is in the container of its address book.
    implementation(project(":datamodule"))

    // Flow is in the public API of the grant store.
    api(libs.jetbrains.kotlinx.coroutines.core)
    implementation(libs.jetbrains.kotlinx.coroutines.android)
    implementation(libs.jetbrains.kotlinx.serialization.json)

    // The grant store writes JSON to one key of a DataStore that the host supplies. DataStore is a
    // parameter of its constructor, thus the scope is `api` and not `implementation`.
    api(libs.androidx.datastore.preferences)

    testImplementation(libs.jetbrains.kotlinx.coroutines.test)
    // Brings androidx.test:core, so Robolectric tests can reach ApplicationProvider.
    testImplementation(libs.androidx.test.ext.junit)
    // The tests of the binders replace each manager with a proxy that answers from the declared type of
    // the result. Only Kotlin reflection can read this type.
    testImplementation(libs.jetbrains.kotlin.reflect)
}
