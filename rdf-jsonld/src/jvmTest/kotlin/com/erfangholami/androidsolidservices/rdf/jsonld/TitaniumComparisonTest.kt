package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfGraphs
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfWriteOptions
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.util.zip.ZipInputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compares this module with the engine that wrote the pods and the stored sessions of today.
 *
 * Three differences are intended. This module keeps the base direction of a text, which Titanium
 * loses. It keeps the case of a language tag. It also accepts an IRI with an illegal character in two
 * places where Titanium refuses the document.
 */
class TitaniumComparisonTest {

    private val format = JsonLdFormat()
    private val base = "https://alice.example/profile/card"

    @Test
    fun bothReadTheDocumentsOfTheW3cInTheSameWay() {
        val files = ZipInputStream(requireNotNull(javaClass.getResourceAsStream("/w3c/json-ld-toRdf.zip"))).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
        val manifest = parseJson(files.getValue("toRdf-manifest.jsonld")) as JsonObject
        val root = manifest.getValue("baseIri").text!!
        val find = { iri: String -> files[iri.removePrefix(root)] }
        val titanium = Titanium(find)

        val differences = (manifest.getValue("sequence") as JsonArray).filterNot { case ->
            val input = (case as JsonObject).getValue("input").text!!
            val base = (case["option"] as? JsonObject)?.get("base")?.text ?: (root + input)
            val mine = runCatching { format.reader.read(files.getValue(input), RdfReadOptions(base, find)) }.getOrNull()
            val theirs = runCatching { titanium.read(files.getValue(input), base) }.getOrNull()
            if (mine == null || theirs == null) mine == theirs else RdfGraphs.isomorphic(theirs, mine)
        }.map { (it as JsonObject).getValue(ID).text!! }

        val withDirection = listOf(1, 2, 3, 4, 5, 6, 9, 10, 11, 12, 13).map { "#tdi" + it.toString().padStart(2, '0') }
        val withIllegalIri = listOf("#te123", "#tli12")
        assertEquals((withDirection + withIllegalIri).sorted(), differences.sorted())
    }

    @Test
    fun bothReadTheDocumentsOfASolidServerInTheSameWay() {
        SolidDocuments.all.forEach { (name, document) ->
            val expected = Titanium { null }.read(document, base)
            assertTrue(expected.isNotEmpty(), name)
            assertSame(expected, format.reader.read(document, RdfReadOptions(base)), name)
        }
    }

    @Test
    fun eachReadsWhatTheOtherWrites() {
        val titanium = Titanium { null }
        val datasets = SolidDocuments.all.map { titanium.read(it.value, base) } + (1..500).map(::randomDataset)
        datasets.forEachIndexed { index, quads ->
            val written = format.writer.write(quads, RdfWriteOptions(PREFIXES))
            assertSame(quads, titanium.read(written, base), "dataset $index, Titanium reads $written")
            val old = titanium.write(quads, PREFIXES)
            assertSame(quads, format.reader.read(old, RdfReadOptions(base)), "dataset $index, this module reads $old")
        }
    }

    private fun assertSame(expected: List<RdfQuad>, actual: List<RdfQuad>, message: String) {
        val wanted = expected.withLowerCaseLanguage()
        val found = actual.withLowerCaseLanguage()
        if (!RdfGraphs.isomorphic(wanted, found)) {
            assertEquals(RdfGraphs.describe(wanted - found), RdfGraphs.describe(found - wanted), message)
        }
    }

    private fun List<RdfQuad>.withLowerCaseLanguage(): Set<RdfQuad> = mapTo(HashSet()) { it.copy(language = it.language?.lowercase()) }

    private fun randomDataset(seed: Int): List<RdfQuad> {
        val random = Random(seed)
        fun resource() = (IRIS + BLANK_NODES).random(random)
        return List(random.nextInt(1, 25)) {
            val graph = if (random.nextInt(5) == 0) listOf("https://alice.example/graph", "_:graph").random(random) else null
            val predicate = PREDICATES.random(random)
            when (random.nextInt(4)) {
                0 -> RdfQuad(resource(), predicate, TEXTS.random(random), XSD_STRING, graph = graph)
                1 -> RdfQuad(resource(), predicate, TEXTS.random(random), XSD_STRING, listOf("en", "de-AT").random(random), graph)
                2 -> RdfQuad(resource(), predicate, TEXTS.random(random), DATATYPES.random(random), graph = graph)
                else -> RdfQuad(resource(), predicate, resource(), graph = graph)
            }
        }.distinct()
    }

    private companion object {
        const val XSD_STRING = "http://www.w3.org/2001/XMLSchema#string"
        const val FOAF = "http://xmlns.com/foaf/0.1/"
        val PREFIXES = mapOf(
            "rdf" to "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "xsd" to "http://www.w3.org/2001/XMLSchema#",
            "ldp" to "http://www.w3.org/ns/ldp#",
            "dc" to "http://purl.org/dc/terms/",
            "dcterms" to "http://purl.org/dc/terms/",
            "solid" to "http://www.w3.org/ns/solid/terms#",
            "foaf" to FOAF,
            "acl" to "http://www.w3.org/ns/auth/acl#",
            "as" to "https://www.w3.org/ns/activitystreams#",
        )
        val BLANK_NODES = listOf("_:b0", "_:b1", "_:n-2")
        val PREDICATES = listOf(
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",
            "${FOAF}name",
            "${FOAF}knows",
            "http://www.w3.org/ns/solid/terms#oidcIssuer",
            "https://vocabulary.example/own/term",
            "urn:example:property",
        )
        val IRIS = listOf(
            "https://alice.example/profile/card#me",
            "https://alice.example/profile/card",
            "https://bob.example/notes/a%20b.ttl?x=1&y=2#z/w",
            FOAF,
            "${FOAF}Person",
            "$FOAF/twice",
            "http://www.w3.org/ns/auth/acl#Read",
            "urn:uuid:7a8f0ee2-8f0b-4c55-9f9c-5a4b3c2d1e0f",
            "mailto:alice@example.com",
        )
        val TEXTS = listOf("", "Alice", "a \"quoted\" text", "two\nlines\tand a tab", "back\\slash", "Zoë 🎟 \u2028", "@id", "_:b0", "42")
        val DATATYPES = listOf("integer", "dateTime", "boolean", "double").map { "http://www.w3.org/2001/XMLSchema#$it" } + "urn:example:type"
    }
}
