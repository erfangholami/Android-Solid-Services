pluginManagement {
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

rootProject.name = "Android Solid Services"
include(":client")
include(":host")
include(":api")
include(":Shared")
include(":ipc")
include(":rdf-core")
include(":rdf-turtle")
include(":rdf-jsonld")
include(":ios-sample")
