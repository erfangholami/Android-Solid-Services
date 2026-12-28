package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The rules that every [RdfFormat] must follow. A format that passes can take the place of another.
 *
 * To test a new format, extend this class in the tests of its module and add this directory to the
 * test sources of that module.
 */
abstract class RdfFormatContract {

    /** The format under test. */
    abstract val format: RdfFormat

    /** A document in this syntax that says `<{base}#it> <urn:p> <{base folder}other>` with relative IRIs. */
    abstract val relativeDocument: String

    /** A text that is not correct in this syntax. */
    abstract val brokenDocument: String

    private val subject = "https://alice.example/card#me"
    private val prefixes = mapOf("foaf" to "http://xmlns.com/foaf/0.1/", "xsd" to XSD, "acl" to "http://www.w3.org/ns/auth/acl#")

    private fun roundTrip(vararg quads: RdfQuad) {
        listOf(RdfWriteOptions(), RdfWriteOptions(prefixes)).forEach { options ->
            val text = format.writer!!.write(quads.toList(), options)
            val restored = format.reader!!.read(text, RdfReadOptions("https://alice.example/other"))
            assertTrue(
                RdfGraphs.isomorphic(quads.toList(), restored),
                "expected\n${RdfGraphs.describe(quads.toList())}\nbut got\n${RdfGraphs.describe(restored)}\nfrom\n$text",
            )
        }
    }

    @Test
    fun anEmptyDocumentRoundTrips() = roundTrip()

    @Test
    fun irisRoundTrip() = roundTrip(
        RdfQuad(subject, TYPE, "http://xmlns.com/foaf/0.1/Person"),
        RdfQuad(subject, "http://xmlns.com/foaf/0.1/knows", "https://bob.example/card#me"),
        RdfQuad(subject, "http://xmlns.com/foaf/0.1/knows", "https://carol.example/card#me"),
        RdfQuad("https://bob.example/card#me", "http://xmlns.com/foaf/0.1/knows", subject),
        RdfQuad("urn:uuid:0f2b0a5c-1111-4444-8888-abcdefabcdef", "http://xmlns.com/foaf/0.1/", "mailto:a@b.example"),
    )

    @Test
    fun irisThatLookLikeShortNamesRoundTrip() = roundTrip(
        RdfQuad("acl:thing", "foaf:knows", "xsd:string"),
        RdfQuad("acl:thing", TYPE, "foaf:Person"),
        RdfQuad(subject, "http://xmlns.com/foaf/0.1/a.b-c.", "http://xmlns.com/foaf/0.1/a/b?c=d&e=(f)#g%20h"),
        RdfQuad(subject, "http://xmlns.com/foaf/0.1/-x", "http://xmlns.com/foaf/0.1///y"),
        RdfQuad(subject, "http://xmlns.com/foaf/0.1/1", "http://xmlns.com/foaf/0.1/é"),
    )

    @Test
    fun literalsKeepTheirTextTypeAndLanguage() = roundTrip(
        RdfQuad(subject, "urn:p", "", STRING),
        RdfQuad(subject, "urn:p", "plain", STRING),
        RdfQuad(subject, "urn:p", "https://looks.like/an-iri", STRING),
        RdfQuad(subject, "urn:p", "_:looksLikeABlankNode", STRING),
        RdfQuad(subject, "urn:p", "tagged", STRING, language = "en"),
        RdfQuad(subject, "urn:p", "tagged", STRING, language = "nl-BE"),
        RdfQuad(subject, "urn:p", "007", "${XSD}integer"),
        RdfQuad(subject, "urn:p", "-7", "${XSD}integer"),
        RdfQuad(subject, "urn:p", "not a number", "${XSD}integer"),
        RdfQuad(subject, "urn:p", "1.50", "${XSD}decimal"),
        RdfQuad(subject, "urn:p", "7", "${XSD}decimal"),
        RdfQuad(subject, "urn:p", "7.", "${XSD}decimal"),
        RdfQuad(subject, "urn:p", "1.5E3", "${XSD}double"),
        RdfQuad(subject, "urn:p", "INF", "${XSD}double"),
        RdfQuad(subject, "urn:p", "true", "${XSD}boolean"),
        RdfQuad(subject, "urn:p", "1", "${XSD}boolean"),
        RdfQuad(subject, "urn:p", "2026-12-27T10:00:00Z", "${XSD}dateTime"),
        RdfQuad(subject, "urn:p", "{\"b\": 1.0, \"a\": [ ]}", "http://www.w3.org/1999/02/22-rdf-syntax-ns#JSON"),
    )

    @Test
    fun aTextWithALanguageNeedsNoDatatypeInAWriter() {
        listOf(null, "${RDF}langString").forEach { datatype ->
            val text = format.writer!!.write(listOf(RdfQuad(subject, "urn:p", "tagged", datatype, "en")), RdfWriteOptions())

            assertEquals(
                listOf(RdfQuad(subject, "urn:p", "tagged", STRING, "en")),
                format.reader!!.read(text, RdfReadOptions()),
            )
        }
    }

    @Test
    fun everyCharacterSurvives() = roundTrip(
        RdfQuad(subject, "urn:p", "line1\nline2\r\n\ttab \"quote\" 'single' back\\slash \u0008\u000C\u0001\u007F", STRING),
        RdfQuad(subject, "urn:p", "\"\"\" ends with a quote \"", STRING),
        RdfQuad(subject, "urn:p", "ends with a backslash \\", STRING),
        RdfQuad(subject, "urn:p", "Één 日本語 \uD83D\uDE80 \u2028\u0085\uFEFF", STRING),
        RdfQuad("https://alice.example/é/日本", "urn:p", "https://alice.example/%C3%A9?q=a+b&c"),
    )

    @Test
    fun blankNodesStayConnected() = roundTrip(
        RdfQuad(subject, "urn:address", "_:home"),
        RdfQuad(subject, "urn:address", "_:work"),
        RdfQuad("_:home", "urn:city", "Amsterdam", STRING),
        RdfQuad("_:work", "urn:city", "Utrecht", STRING),
        RdfQuad("_:work", "urn:near", "_:home"),
        RdfQuad("_:work", "urn:near", "_:work"),
    )

    @Test
    fun listsRoundTrip() = roundTrip(
        RdfQuad(subject, "urn:list", "_:one"),
        RdfQuad("_:one", FIRST, "a", STRING),
        RdfQuad("_:one", REST, "_:two"),
        RdfQuad("_:two", FIRST, "https://bob.example/"),
        RdfQuad("_:two", REST, NIL),
        RdfQuad(subject, "urn:empty", NIL),
    )

    @Test
    fun relativeIrisResolveAgainstTheBase() {
        val quads = format.reader!!.read(relativeDocument, RdfReadOptions("https://alice.example/folder/doc"))

        assertEquals(
            listOf(RdfQuad("https://alice.example/folder/doc#it", "urn:p", "https://alice.example/folder/other")),
            quads,
        )
    }

    @Test
    fun aBrokenDocumentIsAnRdfException() {
        assertFailsWith<RdfException> { format.reader!!.read(brokenDocument, RdfReadOptions()) }
    }

    @Test
    fun anErrorNeverShowsTheDataOfTheDocument() {
        val quads = listOf(
            RdfQuad("https://alice.example/Zebra", "urn:p", "a Zebra", STRING),
            RdfQuad("https://alice.example/Zebra", "urn:p", "a Zebra", language = "en"),
            RdfQuad("https://alice.example/Zebra", "urn:p", "_:b0"),
            RdfQuad("_:b0", "urn:q", "42", "${XSD}integer"),
        )
        val document = format.writer!!.write(quads, RdfWriteOptions(prefixes))
        val broken = document.indices.flatMap { at ->
            val before = document.take(at)
            val after = document.drop(at)
            listOf(before, before + after.drop(1)) + "\"<>[{(:@,.;\\1x \n".map { "$before$it$after" }
        }

        broken.forEach { text ->
            val failure = runCatching { format.reader!!.read(text, RdfReadOptions(subject)) }.exceptionOrNull() ?: return@forEach
            val shown = generateSequence(failure) { it.cause }.joinToString("\n") { it.toString() }
            assertTrue(failure is RdfException, "$shown\nfrom\n$text")
            assertFalse("ebr" in shown, "$shown\nfrom\n$text")
        }
    }

    @Test
    fun deepNestingIsAnErrorAndNotACrash() {
        listOf("[", "(", "{\"urn:p\":", "[{\"urn:p\":").forEach { open ->
            assertFailsWith<RdfException>(open) { format.reader!!.read("<urn:s> <urn:p> $open".repeat(100_000), RdfReadOptions()) }
            assertFailsWith<RdfException>(open) { format.reader!!.read(open.repeat(100_000), RdfReadOptions()) }
            assertFailsWith<RdfException>(open) { format.reader!!.read("<urn:s> <urn:p> " + open.repeat(100_000), RdfReadOptions()) }
        }
    }

    protected companion object {
        const val XSD = "http://www.w3.org/2001/XMLSchema#"
        const val STRING = "${XSD}string"
        const val RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        const val TYPE = "${RDF}type"
        const val FIRST = "${RDF}first"
        const val REST = "${RDF}rest"
        const val NIL = "${RDF}nil"
    }
}
