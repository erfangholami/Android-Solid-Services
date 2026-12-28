import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.jetbrains.kotlin.multiplatform)
    alias(libs.plugins.jetbrains.dokka)
    alias(libs.plugins.vanniktech.maven.publish)
}

kotlin {
    explicitApi()
    jvmToolchain(17)

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {}

    sourceSets {
        commonMain.dependencies {
            api(project(":rdf-core"))
            implementation(libs.jetbrains.kotlinx.serialization.json)
        }
        commonTest {
            // The contract that every format must pass. See RdfFormatContract.
            kotlin.srcDir(rootProject.file("rdf-core/src/formatContract/kotlin"))
            dependencies {
                implementation(libs.jetbrains.kotlin.test)
            }
        }
        jvmTest.dependencies {
            implementation(project(":rdf-turtle"))
            // The reference that the differential tests compare this module with. Never a runtime
            // dependency: it does not run on iOS.
            implementation(libs.titanium.json.ld.jre8)
            implementation(libs.glassfish.jakarta.json)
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
    coordinates("com.erfangholami.androidsolidservices", "rdf-jsonld", rootProject.extra["assVersionName"] as String)

    pom {
        name.set("Android Solid Services - JSON-LD")
        description.set("Reads and writes JSON-LD 1.1 in pure Kotlin.")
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
