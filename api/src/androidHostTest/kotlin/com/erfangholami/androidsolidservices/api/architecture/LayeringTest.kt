package com.erfangholami.androidsolidservices.api.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Executable layering rules for the library.
 *
 * Each rule compares what the sources do against a **baseline** of the violations known when the
 * rule was written, as an equality — so the build fails both when a new violation appears and
 * when a baselined one is fixed without shrinking the baseline. Baselines only ever get smaller.
 */
class LayeringTest {

    @Test
    fun `one data module never imports another`() {
        val violations = mainSources("api")
            .mapNotNull { file ->
                val module = file.dataModuleOf() ?: return@mapNotNull null
                val foreign = DATA_MODULE_IMPORT.findAll(file.readText())
                    .map { it.groupValues[1] }
                    .filter { it.first().isLowerCase() }
                    .filter { it != module && it !in SHARED_DATA_MODULE_PACKAGES }
                    .toSortedSet()
                if (foreign.isEmpty()) null else "${file.relativePath()} -> ${foreign.joinToString()}"
            }
            .toSortedSet()

        assertEquals(
            "data modules are siblings: share code through datamodule/core or Shared, never " +
                "by importing each other (plan §4.3).",
            emptySet<String>(),
            violations,
        )
    }

    @Test
    fun `data modules do not depend on the sharing engine`() {
        val violations = mainSources("api")
            .filter { it.dataModuleOf() != null }
            .filter { it.readText().contains("import $API.sharing.") }
            .map { it.relativePath() }
            .toSortedSet()

        assertEquals(
            "a data module must not reach into sharing; sharing depends on data modules, not " +
                "the other way round (plan §4.2).",
            emptySet<String>(),
            violations,
        )
    }

    @Test
    fun `library code carries no comments except KDoc`() {
        val violations = (LIBRARY_MODULES + RDF_MODULES)
            .flatMap(::mainSources)
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val trimmed = line.trimStart()
                    val isComment = trimmed.startsWith("//") ||
                        (trimmed.startsWith("/*") && !trimmed.startsWith("/**"))
                    if (isComment) "${file.relativePath()}:${index + 1}" else null
                }
            }
            .toSortedSet()

        assertEquals(
            "library code explains itself through KDoc on public declarations; anything a " +
                "comment would say belongs in a test name or a feature doc.",
            emptySet<String>(),
            violations,
        )
    }

    @Test
    fun `only one file names the implementations of the RDF syntaxes`() {
        val users = LIBRARY_MODULES
            .flatMap(::mainSources)
            .filter { RDF_IMPLEMENTATION_IMPORT.containsMatchIn(it.readText()) }
            .map { it.relativePath() }

        assertEquals(
            "everything else reads and writes RDF through SolidRdf.formats, so that a change of the " +
                "implementation is a change of this one file.",
            listOf("shared/rdf/SolidRdf.kt"),
            users,
        )
    }

    @Test
    fun `only the engine names the HTTP library`() {
        val users = LIBRARY_MODULES
            .flatMap(::mainSources)
            .filter { file -> HTTP_LIBRARIES.any { it in file.readText() } }
            .map { it.relativePath() }
            .toSortedSet()

        assertEquals(
            "everything else sends its requests through SolidHttpClient and the port HttpEngine, so that " +
                "each platform can have an engine of its own.",
            setOf(
                "api/transport/Download.kt",
                "api/transport/OkHttpEngine.kt",
                "api/transport/UrlSessionEngine.kt",
            ),
            users,
        )
    }

    @Test
    fun `an RDF module knows the port and nothing else of the library`() {
        val violations = RDF_MODULES
            .flatMap { module -> mainSources(module).map { module to it } }
            .flatMap { (module, file) ->
                val own = "$LIBRARY.rdf.${module.removePrefix("rdf-")}."
                LIBRARY_IMPORT.findAll(file.readText())
                    .map { it.groupValues[1] }
                    .filterNot { it == RDF_QUAD || it.startsWith(own) || PORT_TYPE.matches(it) }
                    .map { "${file.relativePath()} -> $it" }
            }
            .toSortedSet()

        assertEquals(
            "an RDF module depends only on rdf-core. Then another library can take its place.",
            emptySet<String>(),
            violations,
        )
    }

    private fun mainSources(module: String): List<File> =
        File(REPO, "$module/src").listFiles().orEmpty()
            .filter { it.name == "main" || it.name.endsWith("Main") }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" } }
            .also { assertTrue("no sources in $module", it.isNotEmpty()) }

    private fun File.dataModuleOf(): String? =
        DATA_MODULE_PATH.find(relativeTo(REPO).path.replace(File.separatorChar, '/'))
            ?.groupValues?.get(1)

    private fun File.relativePath(): String =
        relativeTo(REPO).path.replace(File.separatorChar, '/').substringAfter("com/erfangholami/androidsolidservices/")

    private companion object {
        const val LIBRARY = "com.erfangholami.androidsolidservices"
        const val API = "$LIBRARY.api"
        const val RDF_QUAD = "$LIBRARY.shared.model.resource.RdfQuad"

        val LIBRARY_MODULES = listOf("Shared", "ipc", "api", "client", "host")
        val RDF_MODULES = listOf("rdf-core", "rdf-turtle", "rdf-jsonld")
        val SHARED_DATA_MODULE_PACKAGES = setOf("typeindex", "core")

        val HTTP_LIBRARIES = listOf("import okhttp3.", "java.net.HttpURLConnection", "import platform.Foundation.NSURLSession")

        val DATA_MODULE_IMPORT = Regex("""import $API\.datamodule\.([a-zA-Z0-9_]+)[.\s]""")
        val DATA_MODULE_PATH = Regex("""api/datamodule/([a-zA-Z0-9_]+)/""")
        val LIBRARY_IMPORT = Regex("""import ($LIBRARY\.\S+)""")
        val RDF_IMPLEMENTATION_IMPORT = Regex("""import $LIBRARY\.rdf\.[a-z][a-z0-9]*\.""")
        val PORT_TYPE = Regex("""$LIBRARY\.rdf\.[A-Z]\w*""")

        val REPO: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile && File(it, "api").isDirectory }
    }
}
