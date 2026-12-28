package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.io.readBytes
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.rdf.RdfSyntaxException
import com.erfangholami.solidservices.rdf.UnsupportedRdfFormatException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SolidResourceParserTest {

    private val folder = "https://alice.pod/notes/"
    private val turtle = "@prefix ldp: <${LDP.NAMESPACE}> . <> a ldp:BasicContainer ; ldp:contains <a>, <b/> ."
    private val jsonLd = """{"@id": "", "${LDP.CONTAINS}": [{"@id": "a"}, {"@id": "b/"}]}"""
    private val nTriples = "<$folder> <${LDP.CONTAINS}> <${folder}a> .\n<$folder> <${LDP.CONTAINS}> <${folder}b/> .\n"

    private fun response(contentType: String?, body: String) = SolidRawResponse(
        200,
        SolidHeaders(contentType?.let { mapOf("Content-Type" to listOf(it)) }.orEmpty()),
        body.encodeToByteArray(),
        folder,
    )

    private fun contained(contentType: String?, body: String): Pair<String, List<String>> {
        val container = SolidResourceParser.parse(response(contentType, body), resourceClass<SolidContainer>())
        return container.getContentType() to container.getContained().map { it.identifier }
    }

    @Test
    fun `a container is read in each syntax and keeps its content type`() {
        val children = listOf("${folder}a", "${folder}b/")

        assertEquals("text/turtle" to children, contained("text/turtle", turtle))
        assertEquals("text/turtle; charset=utf-8" to children, contained("text/turtle; charset=utf-8", turtle))
        assertEquals("application/ld+json" to children, contained("application/ld+json", jsonLd))
        assertEquals("application/n-triples" to children, contained("application/n-triples", nTriples))
    }

    @Test
    fun `an unknown content type is read as JSON-LD and written back as JSON-LD`() {
        val children = listOf("${folder}a", "${folder}b/")

        assertEquals("application/ld+json" to children, contained("text/plain", jsonLd))
        assertEquals("application/ld+json" to children, contained(null, jsonLd))
    }

    @Test
    fun `an RDF syntax without a reader is an error that names the syntax`() {
        val failure = assertFailsWith<UnsupportedRdfFormatException> { contained("application/rdf+xml", "<rdf/>") }

        assertEquals("application/rdf+xml", failure.mediaType)
        assertTrue(SolidError.fromThrowable(failure) is SolidError.Malformed)
    }

    @Test
    fun `a document with a mistake is malformed data`() {
        val failure = assertFailsWith<RdfSyntaxException> { contained("text/turtle", "<> a") }

        assertTrue(SolidError.fromThrowable(failure) is SolidError.Malformed)
    }

    @Test
    fun `a binary resource keeps its bytes also when it is Turtle`() {
        val file = SolidResourceParser.parse(response("text/turtle", turtle), resourceClass<SolidNonRDFResource>())

        assertEquals(turtle, file.getEntity().use { it.readBytes().decodeToString() })
    }

    @Test
    fun `an ACR of Inrupt in its own JSON is read without its context`() {
        val acr = """{"@context": "https://schema.authorization.inrupt.com/v1.jsonld", "id": "$folder?ext=acr"}"""

        val quads = SolidResourceParser.parse(response("application/ld+json", acr), resourceClass<SolidRDFResource>()).getAllQuads()

        assertEquals("$folder?ext=acr", quads.first().subject)
    }
}
