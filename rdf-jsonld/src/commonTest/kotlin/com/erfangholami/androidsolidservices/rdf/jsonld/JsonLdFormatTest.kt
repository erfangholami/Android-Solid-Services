package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfDocumentSource
import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException
import com.erfangholami.androidsolidservices.rdf.RdfWriteOptions
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JsonLdFormatTest {

    private val base = "https://alice.example/inbox/1"
    private val streams = "https://www.w3.org/ns/activitystreams#"
    private val notify = "http://www.w3.org/ns/solid/notifications#"
    private val xsd = "http://www.w3.org/2001/XMLSchema#"
    private val type = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type"

    private fun read(
        document: String,
        format: JsonLdFormat = JsonLdFormat(),
        documents: RdfDocumentSource = RdfDocumentSource.None,
    ): List<RdfQuad> = format.reader.read(document, RdfReadOptions(base, documents))

    @Test
    fun aNotificationReadsWithoutANetwork() {
        listOf("https://www.w3.org/ns/activitystreams", "http://www.w3.org/ns/activitystreams", "https://www.w3.org/ns/activitystreams.jsonld")
            .forEach { context ->
                val document = """
                    {
                      "@context": ["$context", {"@language": "en"}],
                      "id": "",
                      "type": "Offer",
                      "actor": "https://alice.example/profile/card#me",
                      "summary": "Alice shares a folder",
                      "published": "2026-12-27T09:00:00Z",
                      "object": {"id": "https://alice.example/photos/", "type": "Collection"}
                    }
                """

                assertEquals(
                    listOf(
                        RdfQuad(base, type, "${streams}Offer"),
                        RdfQuad(base, "${streams}actor", "https://alice.example/profile/card#me"),
                        RdfQuad(base, "${streams}summary", "Alice shares a folder", "${xsd}string", "en"),
                        RdfQuad(base, "${streams}published", "2026-12-27T09:00:00Z", "${xsd}dateTime"),
                        RdfQuad(base, "${streams}object", "https://alice.example/photos/"),
                        RdfQuad("https://alice.example/photos/", type, "${streams}Collection"),
                    ),
                    read(document),
                )
            }
    }

    @Test
    fun aNotificationChannelReadsWithoutANetwork() {
        listOf("https://www.w3.org/ns/solid/notifications-context/v1", "https://www.w3.org/ns/solid/notification/v1").forEach { context ->
            val document = """
                {
                  "@context": ["$context"],
                  "id": "https://server.example/channel/1",
                  "type": "WebSocketChannel2023",
                  "topic": "https://alice.example/notes/",
                  "receiveFrom": "wss://server.example/channel/1"
                }
            """

            assertEquals(
                listOf(
                    RdfQuad("https://server.example/channel/1", type, "${notify}WebSocketChannel2023"),
                    RdfQuad("https://server.example/channel/1", "${notify}topic", "https://alice.example/notes/"),
                    RdfQuad("https://server.example/channel/1", "${notify}receiveFrom", "wss://server.example/channel/1"),
                ),
                read(document),
            )
        }
    }

    @Test
    fun anUnknownContextHasANameSoThatTheCallerCanLoadIt() {
        val document = """{"@context": "https://contexts.example/a", "@id": "#it", "name": "Alice"}"""
        val missing = assertFailsWith<RdfDocumentRequiredException> { read(document) }
        assertEquals("https://contexts.example/a", missing.iri)

        val documents = RdfDocumentSource { iri ->
            """{"@context": {"name": "http://xmlns.com/foaf/0.1/name"}}""".takeIf { iri == "https://contexts.example/a" }
        }

        assertEquals(
            listOf(RdfQuad("$base#it", "http://xmlns.com/foaf/0.1/name", "Alice", "${xsd}string")),
            read(document, documents = documents),
        )
    }

    @Test
    fun contextsThatNeedTooMuchWorkAreAnError() {
        fun chain(last: Char) = RdfDocumentSource { iri ->
            val next = (iri.last() + 1).takeIf { it <= last }?.let { ", \"@context\": \"https://contexts.example/$it\"" }.orEmpty()
            (0 until 60).joinToString(",", "{\"@context\": {", "}}") { "\"t$it\": {\"@id\": \"urn:t$it\"$next}" }
        }

        fun failure(last: Char) = assertFailsWith<RdfSyntaxException> {
            read("""{"@context": "https://contexts.example/1", "t1": "a"}""", documents = chain(last))
        }.message

        assertEquals(1, read("""{"@context": "https://contexts.example/1", "t1": "a"}""", documents = chain('2')).size)
        assertEquals("JSON-LD: context overflow: the contexts of this document need too much work", failure('6'))
        assertEquals("JSON-LD: context overflow: the contexts of this document have more than 16 levels", failure('9'))
    }

    @Test
    fun numbersGetTheirCanonicalForm() {
        val numbers = mapOf(
            "0" to ("0" to "integer"),
            "-0" to ("0" to "integer"),
            "5.0" to ("5" to "integer"),
            "-12e2" to ("-1200" to "integer"),
            "12345678901234567890" to ("12345678901234567890" to "integer"),
            "1e21" to ("1.0E21" to "double"),
            "5.3" to ("5.3E0" to "double"),
            "-0.001050" to ("-1.05E-3" to "double"),
            "9.2" to ("9.2E0" to "double"),
            "0.99999999999999999" to ("1.0E0" to "double"),
            "1234.56789012345678" to ("1.234567890123457E3" to "double"),
        )

        numbers.forEach { (number, literal) ->
            val quad = read("""{"@id": "#it", "urn:p": $number}""").single()
            assertEquals(literal, quad.`object` to quad.datatype!!.removePrefix(xsd), number)
        }
        assertEquals("5.0E0", read("""{"urn:p": {"@value": 5, "@type": "${xsd}double"}}""").single().`object`)
    }

    @Test
    fun aJsonLiteralGetsItsCanonicalForm() {
        val document = """{"urn:p": {"@type": "@json", "@value": {"b": [56.0, 1E30, 4.50, 2e-3, 1e-7, 333333333.33333329], "a": "\u000f\n\"é"}}}"""

        assertEquals(
            "{\"a\":\"\\u000f\\n\\\"é\",\"b\":[56,1e+30,4.5,0.002,1e-7,333333333.3333333]}",
            read(document).single().`object`,
        )
    }

    @Test
    fun aTextKeepsItsDirectionInTheFormThatTheFormatHas() {
        val document = """{"@id": "#it", "urn:p": {"@value": "שלום", "@language": "he", "@direction": "rtl"}}"""

        assertEquals(
            listOf("https://www.w3.org/ns/i18n#he_rtl" to null),
            read(document).map { it.datatype to it.language },
        )
        assertEquals(
            listOf("${xsd}string" to "he"),
            read(document, JsonLdFormat(direction = JsonLdDirection.OMIT)).map { it.datatype to it.language },
        )
        assertEquals(
            listOf("_:b0", "שלום", "he", "rtl"),
            read(document, JsonLdFormat(direction = JsonLdDirection.COMPOUND_LITERAL)).map { it.`object` },
        )
    }

    @Test
    fun aTextThatIsNotJsonIsAnError() {
        listOf("", "<urn:s> <urn:p> <urn:o> .", """{"@id": abc}""", """{"urn:p": 01}""", """{"urn:p": [1,]}""", """{"a": 1} {"b": 2}""")
            .forEach { document -> assertFailsWith<RdfSyntaxException>(document) { read(document) } }
    }

    @Test
    fun theWriterNamesOnlyThePrefixesThatItUses() {
        val foaf = "http://xmlns.com/foaf/0.1/"
        val me = "https://alice.example/card#me"
        val prefixes = RdfWriteOptions(mapOf("foaf" to foaf, "xsd" to xsd, "acl" to "http://www.w3.org/ns/auth/acl#"))
        val person = listOf(
            RdfQuad(me, "${foaf}name", "Alice", "${xsd}string"),
            RdfQuad(me, type, "${foaf}Person"),
            RdfQuad(me, "${foaf}knows", "https://bob.example/card#me"),
            RdfQuad(me, "${foaf}knows", "_:b0"),
        )

        assertEquals(
            """{"@context":{"foaf":"$foaf"},"@id":"$me","@type":"foaf:Person","foaf:name":"Alice",""" +
                """"foaf:knows":[{"@id":"https://bob.example/card#me"},{"@id":"_:b0"}]}""",
            JsonLdFormat().writer.write(person, prefixes),
        )
        assertEquals(
            """{"@context":{"foaf":"$foaf","xsd":"$xsd"},"@graph":[{"@id":"$me","foaf:age":{"@value":"42","@type":"xsd:integer"}},""" +
                """{"@id":"urn:g","@graph":[{"@id":"_:b0","urn:p":{"@value":"a","@language":"en"}}]}]}""",
            JsonLdFormat().writer.write(
                listOf(RdfQuad(me, "${foaf}age", "42", "${xsd}integer"), RdfQuad("_:b0", "urn:p", "a", language = "en", graph = "urn:g")),
                prefixes,
            ),
        )
        assertEquals("{}", JsonLdFormat().writer.write(emptyList(), prefixes))
    }

    @Test
    fun aPredicateThatIsNotAnIriHasNoPlaceInADocument() {
        assertEquals(emptyList(), read("""{"@id": "#it", "_:p": "a", "relative": "b"}"""))
        listOf("_:p", "relative").forEach { predicate ->
            assertFailsWith<RdfException>(predicate) {
                JsonLdFormat().writer.write(listOf(RdfQuad("urn:s", predicate, "urn:o")), RdfWriteOptions())
            }
        }
    }
}
