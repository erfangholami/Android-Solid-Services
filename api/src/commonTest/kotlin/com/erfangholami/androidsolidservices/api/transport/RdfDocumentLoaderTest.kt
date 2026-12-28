package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.IOException
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RdfDocumentLoaderTest {

    private val name = "https://schema.example/name"
    private val context = """{"@context": {"name": "$name"}}"""
    private val requests = mutableListOf<String>()
    private val answers = mutableMapOf<String, SolidRawResponse>()
    private val loader = RdfDocumentLoader { uri, _ ->
        requests += uri.toString()
        answers[uri.toString()] ?: throw IOException("offline")
    }

    @BeforeTest
    fun clearTheCache() = RdfDocumentLoader.resetForTest()

    private fun answer(
        uri: String,
        body: String,
        status: Int = 200,
        type: String = "application/ld+json",
        link: String = "",
        from: String = uri,
    ) {
        answers[uri] = SolidRawResponse(status, SolidHeaders(mapOf("Content-Type" to listOf(type), "Link" to listOf(link))), body.encodeToByteArray(), from)
    }

    private fun names(vararg contexts: String): List<String> = runBlocking {
        val document = """{"@context": [${contexts.joinToString { "\"$it\"" }}], "@id": "urn:s", "name": "Alice"}"""
        loader.read<List<RdfQuad>> { SolidRdf.formats.read(document, "application/ld+json", RdfReadOptions(documents = it)) }
            .filter { it.predicate == name }.map { it.`object` }
    }

    private fun assertMissing(iri: String) {
        assertEquals(iri, assertFailsWith<RdfDocumentRequiredException> { names(iri) }.iri)
    }

    @Test
    fun `an unknown context is loaded once and then comes from the memory`() {
        answer("https://contexts.example/v1", context)

        assertEquals(listOf("Alice"), names("https://contexts.example/v1"))
        assertEquals(listOf("Alice"), names("https://contexts.example/v1"))

        assertEquals(listOf("https://contexts.example/v1"), requests)
    }

    @Test
    fun `a context can need another context`() {
        answer("https://contexts.example/v2", """{"@context": "v1"}""")
        answer("https://contexts.example/v1", context)

        assertEquals(listOf("Alice"), names("https://contexts.example/v2"))
    }

    @Test
    fun `an http address is loaded with https`() {
        answer("https://contexts.example/v1", context)

        assertEquals(listOf("Alice"), names("http://contexts.example/v1"))
    }

    @Test
    fun `an HTML page can name its context in a Link header`() {
        answer(
            "https://contexts.example/",
            "<html></html>",
            type = "text/html; charset=utf-8",
            link = """</style.css>; rel="stylesheet", </docs/context.jsonld>; rel="alternate"; type="application/ld+json"""",
        )
        answer("https://contexts.example/docs/context.jsonld", context)

        assertEquals(listOf("Alice"), names("https://contexts.example/"))
    }

    @Test
    fun `a context that is not available is an error that names it`() {
        answer("https://contexts.example/gone", "", status = 404)
        answer("https://contexts.example/insecure", context, from = "http://contexts.example/insecure")
        answer("https://contexts.example/large", context + " ".repeat(RdfDocumentLoader.MAX_SIZE))

        assertMissing("https://contexts.example/gone")
        assertMissing("https://contexts.example/insecure")
        assertMissing("https://contexts.example/large")
        assertMissing("file:///etc/hosts")
        assertEquals(3, requests.size)
    }

    @Test
    fun `a network failure stays a network failure`() {
        assertFailsWith<IOException> { names("https://contexts.example/v1") }
    }

    @Test
    fun `a document cannot make the library load documents without end`() {
        repeat(100) { answer("https://contexts.example/$it", context) }
        val many = Array(100) { "https://contexts.example/$it" }

        assertFailsWith<RdfDocumentRequiredException> { names(*many) }

        assertEquals(RdfDocumentLoader.MAX_DOCUMENTS, requests.size)
    }
}
