// A module that is an artifact on Maven Central, that has pages in the API reference, and whose public API
// changes only on purpose.

import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("com.vanniktech.maven.publish")
    id("org.jetbrains.dokka")
}

mavenPublishing {
    coordinates(Library.GROUP, project.name, project.version.toString())

    pom {
        name.set("${Library.NAME} - ${project.name}")
        description.set(provider { requireNotNull(project.description) { "$path has no description" } })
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

dokka {
    dokkaSourceSets.configureEach {
        // These packages have only declarations for the modules of the library.
        perPackageOption {
            matchingRegex.set(""".*\.(implementation|internal|concurrent)(\..*)?""")
            suppress.set(true)
        }
    }
}

// `checkKotlinAbi` compares the public API with the files in <module>/api, and `updateKotlinAbi` records an
// intentional change. Kotlin cannot do this yet for a module that only Android uses.
@OptIn(ExperimentalAbiValidation::class)
pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
    extensions.configure<KotlinMultiplatformExtension> {
        abiValidation {
            filters {
                exclude {
                    annotatedWith.add(Library.INTERNAL_API)
                    // The annotation of a class does not exclude its companion. `LayeringTest` makes sure
                    // that all that is public in such a package has the annotation.
                    byNames.addAll("**.implementation.**", "**.internal.**")
                }
            }
        }
    }
}
