package com.erfangholami.solidservices.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The rules for the layers of the library.
 *
 * Gradle makes sure that a module uses only the modules in its build file. These rules make sure that a
 * build file does not get a module that does not belong there.
 */
class LayeringTest {

    @Test
    fun `each module uses only the modules of the layers below it`() {
        val used = MODULES.associateWith { module ->
            sources(module)
                .flatMap { file -> LIBRARY_IMPORT.findAll(file.readText()).map { it.groupValues[1] } }
                .map(::moduleOf)
                .filter { it != module }
                .toSortedSet()
        }

        assertEquals(
            "a change of this table is a change of the architecture. The kinds of data (contacts and tickets) " +
                "do not know each other, and sharing does not know them. See docs/project/architecture.md.",
            LAYERS.mapValues { it.value.toSortedSet() }.toSortedMap().lines(),
            used.toSortedMap().lines(),
        )
    }

    @Test
    fun `the code of a module is in the package of the module`() {
        val others = MODULES.flatMap { module ->
            sources(module)
                .filterNot { file ->
                    val name = PACKAGE.find(file.readText())?.groupValues?.get(1).orEmpty()
                    moduleOf("$name.") == module && file.parentFile.path.endsWith(name.replace('.', File.separatorChar))
                }
                .map { it.relativePath() }
        }

        assertEquals("a package in two modules breaks R8, the API reference and Java modules.", emptyList<String>(), others)
    }

    @Test
    fun `what is public in an internal package has the mark for it`() {
        val violations = MODULES.flatMap(::sources)
            .filter { file -> file.path.split(File.separatorChar).any { it in INTERNAL_PACKAGES } }
            .flatMap { file ->
                val lines = file.readLines()
                lines.indices
                    .filter { lines[it].startsWith("public ") }
                    .filterNot { index ->
                        lines.subList(0, index).asReversed().takeWhile { it.isNotBlank() }.any { it.startsWith("@InternalSolidApi") }
                    }
                    .map { "${file.relativePath()}:${it + 1}" }
            }

        assertEquals(
            "these packages are not in the API reference, and checkKotlinAbi ignores them. The annotation " +
                "InternalSolidApi tells this to the compiler of an app too.",
            emptyList<String>(),
            violations,
        )
    }

    @Test
    fun `library code carries no comments except KDoc`() {
        val violations = MODULES.flatMap(::sources).flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val trimmed = line.trimStart()
                val isComment = trimmed.startsWith("//") || (trimmed.startsWith("/*") && !trimmed.startsWith("/**"))
                if (isComment) "${file.relativePath()}:${index + 1}" else null
            }
        }

        assertEquals(
            "library code explains itself through KDoc on public declarations; anything a comment would say " +
                "belongs in a test name or a feature doc.",
            emptyList<String>(),
            violations,
        )
    }

    @Test
    fun `only one file names the implementations of the RDF syntaxes`() {
        val users = MODULES.filterNot { it.startsWith("rdf-") }
            .flatMap(::sources)
            .filter { RDF_IMPLEMENTATION_IMPORT.containsMatchIn(it.readText()) }
            .map { it.name }

        assertEquals(
            "all other code reads and writes RDF through SolidRdf.formats, so that a change of the " +
                "implementation is a change of this one file.",
            listOf("SolidRdf.kt"),
            users,
        )
    }

    @Test
    fun `only the engine names the HTTP library`() {
        val users = MODULES.flatMap(::sources)
            .filter { file -> HTTP_LIBRARIES.any { it in file.readText() } }
            .map { it.name }

        assertEquals(
            "all other code sends its requests through SolidHttpClient and the port HttpEngine, so that " +
                "each platform can have an engine of its own.",
            listOf("Download.kt", "OkHttpEngine.kt", "UrlSessionEngine.kt"),
            users.sorted(),
        )
    }

    private fun sources(module: String): List<File> =
        File(REPO, "$module/src").listFiles().orEmpty()
            .filter { it.name == "main" || it.name.endsWith("Main") }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" } }
            .also { assertTrue("no sources in $module", it.isNotEmpty()) }

    private fun moduleOf(name: String): String =
        MODULES.filter { name.startsWith("${packageOf(it)}.") }.maxByOrNull { it.length }
            ?: error("No module has the package of $name.")

    private fun packageOf(module: String): String = "$LIBRARY.${module.removeSuffix("-core").replace('-', '.')}"

    private fun Map<String, Set<String>>.lines(): String =
        entries.joinToString("\n") { (module, others) -> "$module -> ${others.joinToString()}" }

    private fun File.relativePath(): String = relativeTo(REPO).path.replace(File.separatorChar, '/')

    private companion object {
        const val LIBRARY = "com.erfangholami.solidservices"

        val LAYERS: Map<String, Set<String>> = mapOf(
            "rdf-core" to emptySet(),
            "rdf-turtle" to setOf("rdf-core"),
            "rdf-jsonld" to setOf("rdf-core"),
            "core" to setOf("rdf-core", "rdf-jsonld", "rdf-turtle"),
            "http" to setOf("core", "rdf-core"),
            "auth" to setOf("core", "http", "rdf-core"),
            "resources" to setOf("core", "http", "rdf-core"),
            "notifications" to setOf("core", "http", "rdf-core", "resources"),
            "datamodule" to setOf("core", "resources"),
            "sharing-model" to setOf("core", "rdf-core"),
            "sharing" to setOf("core", "http", "notifications", "rdf-core", "resources", "sharing-model"),
            "contacts-model" to setOf("core", "rdf-core"),
            "contacts" to setOf("contacts-model", "core", "datamodule", "http", "resources"),
            "tickets-model" to setOf("core", "rdf-core"),
            "tickets" to setOf("core", "datamodule", "http", "resources", "tickets-model"),
            "ipc" to setOf("core"),
            "client" to setOf("contacts-model", "core", "ipc", "sharing-model", "tickets-model"),
            "host" to setOf(
                "auth",
                "contacts",
                "contacts-model",
                "core",
                "datamodule",
                "ipc",
                "resources",
                "sharing",
                "sharing-model",
                "tickets",
                "tickets-model",
            ),
            "compose" to emptySet(),
        )

        val INTERNAL_PACKAGES = setOf("implementation", "internal")

        val HTTP_LIBRARIES = listOf("import okhttp3.", "java.net.HttpURLConnection", "import platform.Foundation.NSURLSession")

        val PACKAGE = Regex("""^package (\S+)""", RegexOption.MULTILINE)
        val LIBRARY_IMPORT = Regex("""^import ($LIBRARY\.\S+)""", RegexOption.MULTILINE)
        val RDF_IMPLEMENTATION_IMPORT = Regex("""import $LIBRARY\.rdf\.[a-z][a-z0-9]*\.""")

        val REPO: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile && File(it, "gradlew").isFile }

        val MODULES: List<String> = Regex("""^include\(":(\S+)"\)""", RegexOption.MULTILINE)
            .findAll(File(REPO, "settings.gradle.kts").readText())
            .map { it.groupValues[1] }
            .filterNot { it in setOf("bom", "testing", "ios-sample") }
            .toList()
    }
}
