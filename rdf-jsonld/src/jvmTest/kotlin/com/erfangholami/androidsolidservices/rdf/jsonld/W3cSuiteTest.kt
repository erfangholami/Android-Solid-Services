package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.rdf.RdfGraphs
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfWriteOptions
import com.erfangholami.androidsolidservices.rdf.turtle.NQuadsFormat
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Runs the "Transform JSON-LD to RDF" suite of the W3C against the strict reader.
 *
 * Each statement that a test gives also goes through the writer and back.
 */
class W3cSuiteTest {

    private val files: Map<String, String> = ZipInputStream(
        requireNotNull(javaClass.getResourceAsStream("/w3c/json-ld-toRdf.zip")),
    ).use { zip ->
        generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
    }

    private val manifest = parseJson(files.getValue("toRdf-manifest.jsonld")) as JsonObject
    private val baseIri = manifest.getValue("baseIri").text!!

    @Test
    fun jsonLdToRdf() {
        val cases = (manifest.getValue("sequence") as JsonArray).map { it as JsonObject }
        assertEquals(468, cases.size, "the number of tests in the suite")

        val (skipped, active) = cases.partition { it.options().keys.any { name -> name in LEFT_OUT } || it.isForVersion10() }
        assertEquals(20, skipped.size, "the number of tests for functions that this module does not have")

        val failures = active.mapNotNull { case -> check(case)?.let { "${case.getValue(ID).text} ${case.getValue("name").text}: $it" } }
        assertEquals("", failures.joinToString("\n"), "${failures.size} failures")
    }

    private fun check(case: JsonObject): String? {
        val options = case.options()
        val input = case.getValue("input").text!!
        val base = options["base"]?.text ?: (baseIri + input)
        val direction = when (options["rdfDirection"]?.text) {
            "i18n-datatype" -> JsonLdDirection.I18N_DATATYPE
            "compound-literal" -> JsonLdDirection.COMPOUND_LITERAL
            else -> JsonLdDirection.OMIT
        }
        val format = JsonLdFormat(strict = true, direction)
        val readOptions = RdfReadOptions(base) { iri -> files[iri.removePrefix(baseIri)] }
        val expectedError = case["expectErrorCode"]?.text

        val quads = try {
            format.reader.read(files.getValue(input), readOptions)
        } catch (e: RdfException) {
            val code = when (e) {
                is JsonLdException -> e.error.code
                is RdfDocumentRequiredException -> "loading remote context failed"
                else -> "loading document failed"
            }
            return if (code == expectedError) null else "expected ${expectedError ?: "a result"} but got: ${e.message}"
        }
        if (expectedError != null) return "expected $expectedError but got $quads"
        val expected = case["expect"]?.text?.let(files::getValue) ?: return null
        val nQuads = NQuadsFormat(strict = true)
        difference(nQuads.reader.read(expected, RdfReadOptions()), quads)?.let { return it }
        val written = format.writer.write(quads, RdfWriteOptions(PREFIXES))
        return difference(quads, format.reader.read(written, RdfReadOptions()))?.let { "written again as $written: $it" }
    }

    private fun difference(expected: List<RdfQuad>, actual: List<RdfQuad>): String? =
        if (RdfGraphs.isomorphic(expected, actual)) null
        else "expected\n${RdfGraphs.describe(expected)}\nbut got\n${RdfGraphs.describe(actual)}"

    private fun JsonObject.options(): JsonObject = (this["option"] ?: JsonObject(emptyMap())) as JsonObject

    private fun JsonObject.isForVersion10(): Boolean =
        listOf("processingMode", "specVersion").any { options()[it]?.text == "json-ld-1.0" }

    private companion object {
        val LEFT_OUT = setOf("expandContext", "produceGeneralizedRdf")
        val PREFIXES = mapOf("ex" to "http://example.org/", "xsd" to "http://www.w3.org/2001/XMLSchema#", "ec" to "http://example.com/")
    }
}
