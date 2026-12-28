import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.jetbrains.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    // The multiplatform plugin of Android has no lint report of its own.
    alias(libs.plugins.android.lint)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.jetbrains.dokka)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    explicitApi()
    jvmToolchain(17)

    android {
        namespace = "com.erfangholami.androidsolidservices.api"
        compileSdk = 37
        minSdk = 26

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        withHostTest {
            isReturnDefaultValues = true
            // The activity of AppAuth needs the resources of its libraries.
            isIncludeAndroidResources = true
        }
        lint {
            // AGP 9 always generates every report format; only the failure policy is settable.
            abortOnError = true
        }
        optimization {
            consumerKeepRules.apply {
                publish = true
                file("consumer-rules.pro")
            }
        }
    }
    iosArm64()
    iosSimulatorArm64 {
        // The Keychain wants to know which app asks. Without this, the tests cannot use it.
        binaries.getTest(NativeBuildType.DEBUG)
            .linkerOpts("-sectcreate", "__TEXT", "__entitlements", file("src/iosTest/entitlements.plist").path)
    }

    compilerOptions {
        optIn.add("com.erfangholami.androidsolidservices.shared.InternalSolidApi")
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {}

    sourceSets {
        commonMain.dependencies {
            api(project(":Shared"))

            // StateFlow and Flow are in the public API.
            api(libs.jetbrains.kotlinx.coroutines.core)

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            // AppAuth opens the browser for a sign-in and gets the redirect. A consumer of `client` alone
            // gets neither the dependency nor its manifest contributions. No type of AppAuth is in the
            // public API, but an app names net.openid.appauth.RedirectUriReceiverActivity in its manifest
            // to receive an https redirect. Thus the scope is `api` and not `implementation`.
            api(libs.openid.appauth)

            // The HTTP client is not part of the public API: only transport/OkHttpEngine.kt uses it.
            implementation(libs.okhttp)

            implementation(libs.androidx.ktx)

            // Local storage for the sessions
            implementation(libs.androidx.datastore)
            implementation(libs.androidx.datastore.preferences)
        }
        commonTest.dependencies {
            implementation(libs.jetbrains.kotlin.test)
            implementation(libs.jetbrains.kotlinx.coroutines.test)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.okhttp.mockwebserver)
            implementation(libs.mockito.core)
            implementation(libs.org.json)
            implementation(libs.robolectric)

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

mavenPublishing {
    configure(
        KotlinMultiplatform(
            javadocJar = JavadocJar.Empty(),
            sourcesJar = SourcesJar.Sources(),
        ),
    )
    coordinates("com.erfangholami.androidsolidservices", "api", rootProject.extra["assVersionName"] as String)

    pom {
        name.set("Android Solid Services - API")
        description.set("Connecting with Solid server in Android ecosystem for doing authentication, resource management and interacting with data modules.")
        inceptionYear.set("2026")
        url.set("https://github.com/erfangholami/Android-Solid-Services/")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
                distribution.set("https://opensource.org/license/mit")
            }
        }
        developers {
            developer {
                id.set("erfangholami")
                name.set("Erfan Gholami")
                url.set("https://github.com/erfangholami/")
            }
        }
        scm {
            url.set("https://github.com/erfangholami/Android-Solid-Services/")
            connection.set("scm:git:git://github.com/erfangholami/Android-Solid-Services.git")
            developerConnection.set("scm:git:ssh://git@github.com/erfangholami/Android-Solid-Services.git")
        }
    }

    publishToMavenCentral()
    signAllPublications()
}
