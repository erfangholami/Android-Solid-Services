package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfGraphs
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/** Runs the official test suites of the W3C against the strict readers, and against the writers. */
class W3cSuiteTest {

    @Test
    fun turtle() = run("rdf-turtle", TurtleFormat(strict = true), tests = 313)

    @Test
    fun nTriples() = run("rdf-n-triples", NTriplesFormat(strict = true), tests = 70)

    @Test
    fun nQuads() = run("rdf-n-quads", NQuadsFormat(strict = true), tests = 87)

    @Test
    fun theLenientReadersAcceptEveryCorrectDocument() {
        run("rdf-turtle", TurtleFormat(), tests = 313, negative = false)
        run("rdf-n-triples", NTriplesFormat(), tests = 70, negative = false)
        run("rdf-n-quads", NQuadsFormat(), tests = 87, negative = false)
    }

    private fun run(suite: String, format: RdfFormat, tests: Int, negative: Boolean = true) {
        val files = files(suite)
        val manifest = TurtleFormat().reader.read(files.getValue("manifest.ttl"), RdfReadOptions("manifest:/manifest.ttl"))
        val cases = manifest.filter { it.predicate == RDF_TYPE && it.`object`.startsWith(RDFT) }
        assertEquals(tests, cases.size, "the number of tests in $suite")

        val failures = cases.mapNotNull { case ->
            fun property(name: String): String? =
                manifest.firstOrNull { it.subject == case.subject && it.predicate == MF + name }?.`object`?.substringAfterLast('/')

            val action = requireNotNull(property("action"))
            val failure = check(
                case.`object`,
                format,
                document = files.getValue(action),
                base = "https://w3c.github.io/rdf-tests/rdf/rdf11/$suite/$action",
                expected = property("result")?.let(files::getValue),
                negative = negative,
            )
            failure?.let { "${case.subject.substringAfter('#')}: $it" }
        }
        assertEquals("", failures.joinToString("\n"))
    }

    private fun check(type: String, format: RdfFormat, document: String, base: String, expected: String?, negative: Boolean): String? {
        val options = RdfReadOptions(base)
        val quads = try {
            format.reader!!.read(document, options)
        } catch (e: RdfException) {
            return if ("Negative" in type) null else "refused: ${e.message}"
        }
        if ("Negative" in type) return if (negative) "accepted: $quads" else null
        if (expected != null) {
            val wanted = NQuadsFormat(strict = true).reader.read(expected, RdfReadOptions())
            difference(wanted, quads)?.let { return it }
        }
        return difference(quads, format.reader!!.read(format.writer!!.write(quads, PREFIXES), options))?.let { "written again: $it" }
    }

    private fun difference(expected: List<RdfQuad>, actual: List<RdfQuad>): String? =
        if (RdfGraphs.isomorphic(expected, actual)) null
        else "expected\n${RdfGraphs.describe(expected)}\nbut got\n${RdfGraphs.describe(actual)}"

    private fun files(suite: String): Map<String, String> {
        val archive = requireNotNull(javaClass.getResourceAsStream("/w3c/$suite.zip"))
        return ZipInputStream(archive).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
    }

    private companion object {
        const val RDFT = "http://www.w3.org/ns/rdftest#"
        const val MF = "http://www.w3.org/2001/sw/DataAccess/tests/test-manifest#"
        val PREFIXES = com.erfangholami.androidsolidservices.rdf.RdfWriteOptions(
            mapOf("a" to "http://a.example/", "xsd" to "http://www.w3.org/2001/XMLSchema#", "" to "http://example.org/"),
        )
    }
}
