package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.util.toPlainString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream

/**
 * On Android, an app can read a document as a type of its own without a registration. The library then
 * calls the constructor by its signature, which the compiler does not check. These tests pin the
 * signatures, and the rules in `consumer-rules.pro` that keep them in a minified app.
 */
class ConstructorFactoryTest {

    class Note(id: String, type: String, quads: List<RdfQuad>, headers: SolidHeaders) : SolidRDFResource(id, type, quads, headers)

    class Photo(id: String, type: String, body: InputStream, headers: SolidHeaders?) : SolidNonRDFResource(id, type, body, headers)

    class HeadersFirst(id: String, type: String, headers: SolidHeaders?, body: InputStream) : NonRDFResource(id, type, headers, body)

    class WithoutHeaders(id: String, type: String, body: InputStream) : NonRDFResource(id, type, body)

    class AddressOnly(id: String) : SolidRDFResource(id)

    class NoResource

    private val address = "https://alice.pod/a"
    private val headers = SolidHeaders(mapOf("ETag" to listOf("\"1\"")))

    private fun <T : NonRDFResource> file(clazz: Class<T>): T =
        (SolidResourceTypes.factoryFor(clazz) as ResourceFactory.File).create(address, "text/plain", "text".byteInputStream(), headers)

    @Test
    fun `an RDF type with the constructor of the library works without a registration`() {
        val quads = listOf(RdfQuad(address, "https://example.org/p", "text", null, null))

        val factory = SolidResourceTypes.factoryFor(Note::class.java) as ResourceFactory.Rdf
        val note = factory.create(address, "text/turtle", quads, headers)

        assertEquals(address, note.getIdentifier())
        assertEquals("text/turtle", note.getContentType())
        assertEquals(quads, note.getAllQuads())
        assertEquals("\"1\"", note.getHeaders()["ETag"])
    }

    @Test
    fun `a file type can have one of three constructors`() {
        listOf(Photo::class.java, HeadersFirst::class.java, WithoutHeaders::class.java).forEach { type ->
            val file = file(type)

            assertEquals(type, file.javaClass)
            assertEquals(address, file.getIdentifier())
            assertEquals("text/plain", file.getContentType())
            assertEquals("text", file.getEntity().toPlainString())
        }
        assertEquals("\"1\"", file(HeadersFirst::class.java).getHeaders()["ETag"])
    }

    @Test
    fun `a type without such a constructor is refused`() {
        val factory = SolidResourceTypes.factoryFor(AddressOnly::class.java) as ResourceFactory.Rdf
        assertThrows(NoSuchMethodException::class.java) { factory.create(address, "text/turtle", emptyList(), headers) }

        val other = SolidResourceTypes.factoryFor(NoResource::class.java) as ResourceFactory.File
        assertThrows(NoSuchMethodException::class.java) { other.create(address, "text/plain", "".byteInputStream(), headers) }
    }

    @Test
    fun `the R8 rules keep the constructors that the library looks up`() {
        val rules = File("consumer-rules.pro").readLines().filterNot { it.startsWith("#") }.joinToString(" ").replace(Regex("\\s+"), " ")
        val text = "java.lang.String"
        val stream = "java.io.InputStream"
        val headers = "com.erfangholami.androidsolidservices.shared.http.SolidHeaders"
        val resource = "com.erfangholami.androidsolidservices.shared.model.resource"

        assertTrue(rules, "class * extends $resource.RDFResource { <init>($text, $text, java.util.List, $headers); }" in rules)
        assertTrue(
            rules,
            "class * extends $resource.NonRDFResource { <init>($text, $text, $stream); " +
                "<init>($text, $text, $headers, $stream); <init>($text, $text, $stream, $headers); }" in rules,
        )
    }
}
