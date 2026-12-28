package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

internal class NQuadsReader(document: String, baseIri: String?, private val graphs: Boolean, private val strict: Boolean) {

    private val scanner = TermScanner(document, strict)
    private val base = baseIri?.let(Iri::parse)
    private val quads = ArrayList<RdfQuad>()

    fun read(): List<RdfQuad> {
        scanner.skipBlanks()
        while (!scanner.atEnd) {
            quads.add(statement())
            endOfLine()
            scanner.skipBlanks()
        }
        return quads
    }

    private fun statement(): RdfQuad {
        val subject = resource("a subject")
        scanner.skipSpaces()
        val predicate = iri()
        scanner.skipSpaces()
        val statement = if (scanner.peek() == '"') {
            literal(subject, predicate)
        } else {
            RdfQuad(subject, predicate, resource("an object"))
        }
        scanner.skipSpaces()
        val graph = if (graphs && scanner.peek() != '.') resource("a graph name or '.'") else null
        scanner.skipSpaces()
        scanner.expect('.')
        return if (graph == null) statement else statement.copy(graph = graph)
    }

    private fun endOfLine() {
        scanner.skipSpaces()
        if (scanner.peek() == '#') scanner.skipComment()
        if (strict && !scanner.atEndOfLine) scanner.failAtUnexpected("the end of the line")
    }

    private fun literal(subject: String, predicate: String): RdfQuad {
        val value = scanner.string(longQuotes = false)
        return when {
            scanner.peek() == '@' -> RdfQuad(subject, predicate, value, XSD_STRING, scanner.languageTag())
            scanner.peek() == '^' && scanner.peek(1) == '^' -> {
                scanner.advance(2)
                RdfQuad(subject, predicate, value, iri())
            }

            else -> RdfQuad(subject, predicate, value, XSD_STRING)
        }
    }

    private fun resource(expected: String): String = when {
        scanner.peek() == '<' -> iri()
        scanner.peek() == '_' && scanner.peek(1) == ':' -> "_:${scanner.blankNodeLabel()}"
        else -> scanner.failAtUnexpected(expected)
    }

    private fun iri(): String {
        val start = scanner.position
        val value = scanner.iriReference()
        if (Iri.isAbsolute(value)) return value
        if (strict) scanner.fail("A relative IRI is not allowed", start)
        return base?.resolve(value)?.toString() ?: value
    }
}

internal class NQuadsWriter(private val quads: List<RdfQuad>, private val graphs: Boolean) {

    private val terms = TermWriter(quads)

    fun write(): String = buildString(quads.size * LINE_LENGTH) {
        quads.forEach { quad ->
            if (quad.graph != null && !graphs) throw RdfException("N-Triples cannot express a named graph")
            append(terms.resource(quad.subject)).append(' ')
            append(terms.iri(quad.predicate)).append(' ')
            append(if (quad.isLiteralObject) terms.literal(quad, terms::iri) else terms.resource(quad.`object`)).append(' ')
            quad.graph?.let { append(terms.resource(it)).append(' ') }
            append(".\n")
        }
    }

    private companion object {
        const val LINE_LENGTH = 80
    }
}
