import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.jetbrains.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    // The multiplatform plugin of Android has no lint report of its own.
    alias(libs.plugins.android.lint)
    // Parcelize works only when it comes after the Android plugin.
    alias(libs.plugins.jetbrains.kotlin.parcelize)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.jetbrains.dokka)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    explicitApi()
    jvmToolchain(17)

    android {
        namespace = "com.erfangholami.androidsolidservices.shared"
        compileSdk = 37
        minSdk = 26

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        withHostTest {
            isReturnDefaultValues = true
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
    iosSimulatorArm64()

    compilerOptions {
        optIn.add("com.erfangholami.androidsolidservices.shared.InternalSolidApi")
        freeCompilerArgs.addAll(
            // The common models carry an annotation of their own, because kotlinx.parcelize exists only
            // on Android.
            "-P",
            "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=" +
                "com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize",
            "-Xexpect-actual-classes",
        )
    }

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            exclude {
                annotatedWith.add("com.erfangholami.androidsolidservices.shared.InternalSolidApi")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Deliberately no AppAuth here. Shared once exposed it via `Profile.authState`, which put
            // AppAuth on every `client` consumer's classpath *and* merged its RedirectUriReceiverActivity
            // into their manifest — so a third-party app could not build until it declared an
            // `appAuthRedirectScheme` placeholder for a browser flow it never runs. Profile now lives in
            // `api`, next to the only code that authenticates. Keep authentication types out of Shared.

            // The port for RDF is part of the public API: an app can install a format of its own. The two
            // implementations are only the defaults that shared/rdf/SolidRdf.kt puts in place.
            api(project(":rdf-core"))
            implementation(project(":rdf-turtle"))
            implementation(project(":rdf-jsonld"))

            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.jetbrains.kotlin.test)
            implementation(libs.jetbrains.kotlinx.coroutines.core)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.robolectric)
        }
    }
}

mavenPublishing {
    configure(
        KotlinMultiplatform(
            javadocJar = JavadocJar.Empty(),
            sourcesJar = SourcesJar.Sources(),
        ),
    )
    coordinates("com.erfangholami.androidsolidservices", "shared", rootProject.extra["assVersionName"] as String)

    pom {
        name.set("Android Solid Services - Shared")
        description.set("A set of classes needed for SolidAndroidServices and it's dependencies.")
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
