import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    id("solidservices.multiplatform")
    id("solidservices.publication")
    id("org.jetbrains.kotlin.plugin.serialization")
}

description = "Sign-in with Solid-OIDC, and the sessions of more than one account."

kotlin {
    iosSimulatorArm64 {
        // The Keychain wants to know which app asks. Without this, the tests cannot use it.
        binaries.getTest(NativeBuildType.DEBUG)
            .linkerOpts("-sectcreate", "__TEXT", "__entitlements", file("src/iosTest/entitlements.plist").path)
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":http"))

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            // AppAuth opens the browser for a sign-in and gets the redirect. No type of AppAuth is in the
            // public API, but an app names net.openid.appauth.RedirectUriReceiverActivity in its manifest
            // to receive an https redirect. Thus the scope is `api` and not `implementation`.
            api(libs.openid.appauth)

            implementation(libs.androidx.ktx)

            // Local storage for the sessions
            implementation(libs.androidx.datastore)
            implementation(libs.androidx.datastore.preferences)
        }
        commonTest.dependencies {
            implementation(project(":testing"))

            // The live tests sign in to a server, and then they use each feature of the library.
            implementation(project(":resources"))
            implementation(project(":notifications"))
            implementation(project(":sharing"))
            implementation(project(":contacts"))
            implementation(project(":tickets"))
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.mockito.core)
            implementation(libs.org.json)

            // A second opinion about the tokens that the library signs and checks.
            implementation(libs.io.jsonwebtoken.api)
            runtimeOnly(libs.io.jsonwebtoken.impl)
            runtimeOnly(libs.io.jsonwebtoken.orgjson)
        }
    }
}

// The live tests run against these servers. See docs/project/contributing.md.
val solidServers = providers.systemProperty("solidServers").orElse("")

// The tests of the Keychain need a simulator that runs already. See docs/project/contributing.md.
val iosDevice = providers.gradleProperty("iosDevice")

tasks.withType<Test>().configureEach {
    systemProperty("solidServers", solidServers.get())
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_SOLID_SERVERS", solidServers.get())
    if (iosDevice.isPresent) {
        standalone.set(false)
        device.set(iosDevice)
    }
}
