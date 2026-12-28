pluginManagement {
    // The convention plugins `solidservices.*`: what the build files of the modules have in common.
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        mavenLocal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()
    }
}

rootProject.name = "SolidServices"

// The name of a module is also the name of its artifact: com.erfangholami.solidservices:<module>.

// RDF. Each syntax is a module of its own, thus an app can replace it.
include(":rdf-core")
include(":rdf-turtle")
include(":rdf-jsonld")

// The pod, for Android and iOS.
include(":core")
include(":http")
include(":auth")
include(":resources")
include(":notifications")

// Sharing, and the kinds of data. A model has no code that talks to a pod.
include(":sharing-model")
include(":sharing")
include(":datamodule")
include(":contacts-model")
include(":contacts")
include(":tickets-model")
include(":tickets")

// The pod through another app, only for Android.
include(":ipc")
include(":client")
include(":host")

// Parts of a screen, only for Android.
include(":compose")

// The versions of all artifacts in one place.
include(":bom")

// Not published.
include(":testing")
include(":ios-sample")
