package com.erfangholami.androidsolidservices.shared.rdf

import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfWriter
import com.erfangholami.androidsolidservices.rdf.UnsupportedRdfFormatException
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.RDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.util.toPlainString
import com.erfangholami.androidsolidservices.shared.vocab.AS
import com.erfangholami.androidsolidservices.shared.vocab.FOAF
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import com.erfangholami.androidsolidservices.shared.vocab.XSD
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SolidRdfTest {

    private val card = "https://alice.pod/profile/card"
    private val me = "$card#me"
    private val profile = listOf(
        RdfQuad(me, RDF.TYPE, FOAF.PERSON),
        RdfQuad(me, FOAF.NAME, "Alice", XSD.STRING),
        RdfQuad(me, FOAF.KNOWS, "_:friend"),
        RdfQuad("_:friend", FOAF.NAME, "Bob", XSD.STRING),
    )

    @AfterTest
    fun restoreTheDefaults() = SolidRdf.install(SolidRdf.defaults)

    private fun RDFResource.text() = getEntity().toPlainString()

    @Test
    fun `the library asks for Turtle first and accepts the other formats`() {
        assertEquals(
            "text/turtle, application/ld+json;q=0.9, application/n-triples;q=0.8, application/n-quads;q=0.7",
            SolidRdf.formats.acceptHeader,
        )
    }

    @Test
    fun `an Activity Streams notification parses without the network`() {
        val quads = RDFResource.parseJsonLd(
            """
            {
              "@context": "https://www.w3.org/ns/activitystreams",
              "id": "https://alice.pod/inbox/offer-1",
              "type": "Offer",
              "actor": "https://alice.pod/profile/card#me",
              "object": "https://alice.pod/photos/"
            }
            """.trimIndent(),
            "https://alice.pod/inbox/offer-1",
        )

        val objectQuad = quads.single { it.predicate == AS.OBJECT }
        assertEquals("https://alice.pod/inbox/offer-1", objectQuad.subject)
        assertEquals("https://alice.pod/photos/", objectQuad.`object`)
    }

    @Test
    fun `an unknown context is an error that names the missing document`() {
        val failure = assertFailsWith<RdfDocumentRequiredException> {
            RDFResource.parseJsonLd("""{"@context": "https://example.org/ctx", "name": "Alice"}""")
        }

        assertEquals("https://example.org/ctx", failure.iri)
    }

    @Test
    fun `a resource writes itself in the syntax of its content type`() {
        listOf("text/turtle", "text/turtle; charset=utf-8", "application/ld+json", "application/n-triples").forEach { type ->
            val text = RDFResource(card, type, profile).text()

            val quads = SolidRdf.formats.read(text, type, RdfReadOptions(card))

            val friend = quads.single { it.predicate == FOAF.KNOWS }.`object`
            assertEquals(profile.map { it.withFriend(friend) }.toSet(), quads.toSet(), type)
        }
    }

    @Test
    fun `Turtle uses the short names of the Solid vocabularies`() {
        assertEquals(
            """
            @prefix foaf: <http://xmlns.com/foaf/0.1/> .

            <https://alice.pod/profile/card#me> a foaf:Person ;
                foaf:name "Alice" .

            """.trimIndent(),
            RDFResource(card, "text/turtle", profile.take(2)).text(),
        )
    }

    @Test
    fun `a content type without a writer is an error`() {
        val failure = assertFailsWith<UnsupportedRdfFormatException> {
            RDFResource(card, "application/rdf+xml", profile).getEntity()
        }

        assertEquals("application/rdf+xml", failure.mediaType)
    }

    @Test
    fun `an installed format takes the place of a default format`() {
        SolidRdf.install(
            SolidRdf.defaults + object : RdfFormat {
                override val mediaTypes = listOf("text/turtle")
                override val writer = RdfWriter { quads, _ -> "# ${quads.size} statements" }
            },
        )

        assertEquals("# 4 statements", RDFResource(card, "text/turtle", profile).text())
        assertEquals(false, SolidRdf.formats.canRead("text/turtle"))
    }

    @Test
    fun `a stored WebID is JSON-LD also when the server sent Turtle`() {
        val stored = WebId.writeToString(WebId(me, "text/turtle", profile.take(2)))!!

        val dataset = Json.parseToJsonElement(stored).jsonObject.getValue("dataset").jsonPrimitive.content
        assertEquals(profile.take(2), RDFResource.parseJsonLd(dataset))

        val restored = WebId.readFromString(stored)
        assertEquals("text/turtle", restored.getContentType())
        assertEquals(profile.take(2), restored.getAllQuads())
    }

    private fun RdfQuad.withFriend(label: String) = copy(
        subject = if (subject == "_:friend") label else subject,
        `object` = if (`object` == "_:friend") label else `object`,
    )
}
