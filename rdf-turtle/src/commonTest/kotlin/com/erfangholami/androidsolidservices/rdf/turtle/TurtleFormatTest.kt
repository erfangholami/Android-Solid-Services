package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException
import com.erfangholami.androidsolidservices.rdf.RdfWriteOptions
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TurtleFormatTest {

    private val base = "https://alice.example/notes/"
    private val format = TurtleFormat()

    private fun read(document: String): List<RdfQuad> = format.reader.read(document, RdfReadOptions(base))

    @Test
    fun aContainerListingReads() {
        val quads = read(
            """
            @prefix dc: <http://purl.org/dc/terms/>.
            @prefix ldp: <http://www.w3.org/ns/ldp#>.
            @prefix posix: <http://www.w3.org/ns/posix/stat#>.
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#>.

            <> a ldp:Container, ldp:BasicContainer, ldp:Resource;
                dc:modified "2026-12-27T09:00:00.000Z"^^xsd:dateTime;
                ldp:contains <first.ttl>, <photo%201.png>.
            <first.ttl> a ldp:Resource; posix:mtime 1798362000; posix:size 377 .
            """.trimIndent(),
        )

        val ldp = "http://www.w3.org/ns/ldp#"
        assertEquals(
            listOf(
                RdfQuad(base, RDF_TYPE, "${ldp}Container"),
                RdfQuad(base, RDF_TYPE, "${ldp}BasicContainer"),
                RdfQuad(base, RDF_TYPE, "${ldp}Resource"),
                RdfQuad(base, "http://purl.org/dc/terms/modified", "2026-12-27T09:00:00.000Z", "http://www.w3.org/2001/XMLSchema#dateTime"),
                RdfQuad(base, "${ldp}contains", "${base}first.ttl"),
                RdfQuad(base, "${ldp}contains", "${base}photo%201.png"),
                RdfQuad("${base}first.ttl", RDF_TYPE, "${ldp}Resource"),
                RdfQuad("${base}first.ttl", "http://www.w3.org/ns/posix/stat#mtime", "1798362000", XSD_INTEGER),
                RdfQuad("${base}first.ttl", "http://www.w3.org/ns/posix/stat#size", "377", XSD_INTEGER),
            ),
            quads,
        )
    }

    @Test
    fun nestedNodesFollowTheStatementThatNamesThem() {
        assertEquals(
            listOf(
                RdfQuad("urn:s", "urn:p", "_:b0"),
                RdfQuad("_:b0", "urn:q", "_:b1"),
                RdfQuad("_:b1", RDF_FIRST, "1", XSD_INTEGER),
                RdfQuad("_:b1", RDF_REST, "_:b2"),
                RdfQuad("_:b2", RDF_FIRST, "_:b3"),
                RdfQuad("_:b2", RDF_REST, RDF_NIL),
                RdfQuad("urn:s", "urn:p", "_:b3"),
            ),
            read("<urn:s> <urn:p> [ <urn:q> ( 1 _:b0 ) ], _:b0 ."),
        )
    }

    @Test
    fun aStatementEndsDirectlyAfterANumberANameOrAKeyword() {
        assertEquals(
            listOf("1" to XSD_INTEGER, "1.5" to XSD_DECIMAL, "true" to XSD_BOOLEAN, "urn:x:a.b" to null),
            read("@prefix x: <urn:x:>. <urn:s> <urn:p> 1.<urn:s> <urn:p> 1.5.<urn:s> <urn:p> true.<urn:s> <urn:p> x:a.b.")
                .map { it.`object` to it.datatype },
        )
    }

    @Test
    fun anIriWithASpaceReadsUnlessTheReaderIsStrict() {
        val document = "<my file> <urn:p> <C:\\files> ."

        assertEquals(RdfQuad("${base}my file", "urn:p", "C:\\files"), read(document).single())
        assertFailsWith<RdfSyntaxException> { TurtleFormat(strict = true).reader.read(document, RdfReadOptions(base)) }
    }

    @Test
    fun aMistakeNamesItsLineAndColumn() {
        val failure = assertFailsWith<RdfSyntaxException> { read("<urn:s> <urn:p> 1 .\n<urn:s> foaf:name 2 .") }

        assertEquals(2, failure.line)
        assertEquals(13, failure.column)
        assertEquals("The prefix 'foaf:' has no definition (line 2, column 13)", failure.message)
    }

    @Test
    fun aByteOrderMarkIsNotPartOfTheDocument() {
        assertEquals(1, read("\uFEFF<urn:s> <urn:p> 1 .").size)
    }

    @Test
    fun theWriterGroupsStatementsAndNamesOnlyThePrefixesThatItUses() {
        val me = "https://alice.example/card#me"
        val foaf = "http://xmlns.com/foaf/0.1/"
        val text = format.writer.write(
            listOf(
                RdfQuad(me, "${foaf}name", "Alice \"Al\"", XSD_STRING),
                RdfQuad(me, RDF_TYPE, "${foaf}Person"),
                RdfQuad(me, "${foaf}knows", "https://bob.example/card#me"),
                RdfQuad(me, "${foaf}knows", "_:b0"),
                RdfQuad("_:b0", "${foaf}age", "42", XSD_INTEGER),
                RdfQuad("_:b0", "${foaf}birthday", "12-27", "http://www.w3.org/2001/XMLSchema#gMonthDay"),
                RdfQuad("_:b0", "${foaf}nick", "bo", language = "en"),
            ),
            RdfWriteOptions(mapOf("rdf" to "http://www.w3.org/1999/02/22-rdf-syntax-ns#", "foaf" to foaf)),
        )

        assertEquals(
            """
            @prefix foaf: <http://xmlns.com/foaf/0.1/> .

            <https://alice.example/card#me> a foaf:Person ;
                foaf:name "Alice \"Al\"" ;
                foaf:knows <https://bob.example/card#me>, _:b0 .

            _:b0 foaf:age 42 ;
                foaf:birthday "12-27"^^<http://www.w3.org/2001/XMLSchema#gMonthDay> ;
                foaf:nick "bo"@en .

            """.trimIndent(),
            text,
        )
    }

    @Test
    fun aHostileIriCannotLeaveItsBrackets() {
        val hostile = RdfQuad("urn:s", "urn:p", "urn:x> . <urn:evil> <urn:p> <urn:y")

        assertEquals(listOf(hostile), read(format.writer.write(listOf(hostile), RdfWriteOptions())))
    }

    @Test
    fun aWriterRefusesWhatItCannotExpress() {
        val inGraph = listOf(RdfQuad("urn:s", "urn:p", "urn:o", graph = "urn:g"))

        assertFailsWith<RdfException> { format.writer.write(inGraph, RdfWriteOptions()) }
        assertFailsWith<RdfException> { NTriplesFormat().writer.write(inGraph, RdfWriteOptions()) }
        assertFailsWith<RdfException> { format.writer.write(listOf(RdfQuad("urn:s", "_:p", "urn:o")), RdfWriteOptions()) }
        assertEquals("<urn:s> <urn:p> <urn:o> <urn:g> .\n", NQuadsFormat().writer.write(inGraph, RdfWriteOptions()))
    }

    @Test
    fun aBlankNodeWithAnIllegalLabelGetsANewOne() {
        val quads = listOf(RdfQuad("_:n0", "urn:p", "_:a/b c"), RdfQuad("_:a/b c", "urn:p", "_:n0"))

        assertEquals("_:n0 <urn:p> _:n1 .\n_:n1 <urn:p> _:n0 .\n", NTriplesFormat().writer.write(quads, RdfWriteOptions()))
    }
}
