import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** What all modules have in common. */
internal object Library {

    const val NAME = "Solid Services"

    /** The group of the Maven artifacts, and the package that all code is in. */
    const val GROUP = "com.erfangholami.solidservices"

    const val COMPILE_SDK = 37
    const val MIN_SDK = 26
    const val JAVA = 17

    /** Marks what is public only because Kotlin has no visibility for a group of modules. */
    const val INTERNAL_API = "$GROUP.core.InternalSolidApi"
}

/** The package of this module: `contacts-model` has `com.erfangholami.solidservices.contacts.model`. */
internal val Project.modulePackage: String
    get() = "${Library.GROUP}.${name.removeSuffix("-core").replace('-', '.')}"

internal val Project.catalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.library(alias: String) = findLibrary(alias).get()

internal fun VersionCatalog.version(alias: String): String = findVersion(alias).get().requiredVersion

/**
 * The version of all artifacts. It comes from git, thus a release is a tag, and nobody edits a version.
 *
 * On the tag `v1.0.0` it is `1.0.0`. After this tag, it also has the distance and the commit
 * (`1.0.0-3-g1a2b3c4`), and `-dirty` when files are different. `-PlibraryVersion=X.Y.Z` replaces it: for a
 * build without git, and to publish an unreleased version to the local Maven repository.
 */
internal fun Project.versionFromGit(): String {
    val described = providers.gradleProperty("libraryVersion").orElse(
        providers.exec {
            // In a composite build, the working directory of the process is in the other build.
            workingDir = rootDir
            commandLine("git", "describe", "--tags", "--match", "v[0-9]*", "--dirty")
            isIgnoreExitValue = true
        }.standardOutput.asText.map(String::trim),
    )
    return runCatching { described.get() }.getOrDefault("").removePrefix("v").ifEmpty { "0.0.0-unknown" }
}
