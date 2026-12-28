plugins {
    id("solidservices.android")
    id("solidservices.publication")
}

description = "Uses the pod of a person through Solid Share, without a sign-in in your app."

android {
    defaultConfig {
        // The APK of the tests is an application, thus the placeholder of AppAuth must have a value. No
        // test starts a sign-in.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.erfangholami.solidservices.client.test"
    }

    testOptions {
        // Robolectric reads the merged resources and the merged manifest.
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/LICENSE",
            "META-INF/NOTICE",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE.txt",
            "META-INF/NOTICE.txt",
            "META-INF/NOTICE.md",
            "META-INF/ASL2.0",
        )
    }
}

dependencies {
    api(project(":ipc"))
    // The contracts AuthorizeWithSolid and ChooseSolidAccount extend ActivityResultContract.
    api(libs.androidx.activity)
    // Each client tells the state of its connection as a Flow.
    api(libs.jetbrains.kotlinx.coroutines.core)
    implementation(libs.jetbrains.kotlinx.coroutines.android)

    // Brings androidx.test:core, so Robolectric tests can reach ApplicationProvider.
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.jetbrains.kotlinx.coroutines.test)

    // The tests on a device run the real binders of the host in a process of their own. Thus the guard
    // that the client meets there is the guard that Solid Share has.
    androidTestImplementation(project(":host"))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.jetbrains.kotlinx.coroutines.test)
}
