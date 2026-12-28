plugins {
    id("solidservices.android")
    id("solidservices.publication")
    id("org.jetbrains.kotlin.plugin.compose")
}

description = "The button Sign in with Solid, for Jetpack Compose."

android {
    resourcePrefix = "solidservices_"

    buildFeatures {
        compose = true
    }

    testOptions {
        // Robolectric reads the text and the logo of the button.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    // The annotation of the other modules does not exist here.
    compilerOptions.optIn.empty()
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
}
