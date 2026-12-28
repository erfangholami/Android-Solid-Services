package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.turtle.TermScanner.NumberKind
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

internal class TurtleReader(document: String, baseIri: String?, strict: Boolean) {

    private val scanner = TermScanner(document, strict)
    private var base: Iri? = baseIri?.let(Iri::parse)
    private val prefixes = HashMap<String, String>()
    private val labels = HashMap<String, String>()
    private val quads = ArrayList<RdfQuad>()
    private var blankNodes = 0
    private var depth = 0

    fun read(): List<RdfQuad> {
        scanner.skipBlanks()
        while (!scanner.atEnd) {
            statement()
            scanner.skipBlanks()
        }
        return quads
    }

    private fun statement() {
        if (scanner.peek() == '@') {
            scanner.advance()
            val name = scanner.word()
            if (!directive(name)) scanner.fail("The directive '@$name' is unknown")
            end()
            return
        }
        val start = scanner.position
        val word = scanner.word()
        if (scanner.peek() != ':' && directive(word.lowercase())) return
        scanner.advance(start - scanner.position)
        triples()
        end()
    }

    private fun end() {
        scanner.skipBlanks()
        scanner.expect('.')
    }

    private fun directive(name: String): Boolean {
        when (name) {
            "prefix" -> {
                scanner.skipBlanks()
                val prefix = scanner.word()
                scanner.expect(':')
                scanner.skipBlanks()
                prefixes[prefix] = resolve(scanner.iriReference())
            }

            "base" -> {
                scanner.skipBlanks()
                base = Iri.parse(resolve(scanner.iriReference()))
            }

            else -> return false
        }
        return true
    }

    private fun triples() {
        when (scanner.peek()) {
            '[' -> {
                val node = newBlankNode()
                val hasProperties = blankNodeProperties(node)
                scanner.skipBlanks()
                if (!hasProperties || scanner.peek() != '.') predicatesAndObjects(node)
            }

            '(' -> predicatesAndObjects(collection { })
            else -> predicatesAndObjects(iriOrLabel("a subject"))
        }
    }

    private fun predicatesAndObjects(subject: String) {
        while (true) {
            scanner.skipBlanks()
            val predicate = predicate()
            do {
                scanner.skipBlanks()
                obj(subject, predicate)
                scanner.skipBlanks()
            } while (skip(','))
            if (!skip(';')) return
            do scanner.skipBlanks() while (skip(';'))
            if (scanner.atEnd || scanner.peek() == '.' || scanner.peek() == ']') return
        }
    }

    private fun skip(c: Char): Boolean = (scanner.peek() == c && !scanner.atEnd).also { if (it) scanner.advance() }

    private fun predicate(): String {
        if (scanner.peek() == '<') return resolve(scanner.iriReference())
        val word = scanner.word()
        if (word == "a" && scanner.peek() != ':') return RDF_TYPE
        return prefixedName(word, "a predicate")
    }

    private fun obj(subject: String, predicate: String) {
        val c = scanner.peek()
        when {
            c == '[' -> {
                val node = newBlankNode()
                add(subject, predicate, node)
                blankNodeProperties(node)
            }

            c == '(' -> collection { head -> add(subject, predicate, head) }
            c == '"' || c == '\'' -> literal(subject, predicate)
            c.isDigitCharacter() || c == '+' || c == '-' || (c == '.' && scanner.peek(1).isDigitCharacter()) -> {
                val (value, kind) = scanner.number()
                val type = when (kind) {
                    NumberKind.INTEGER -> XSD_INTEGER
                    NumberKind.DECIMAL -> XSD_DECIMAL
                    NumberKind.DOUBLE -> XSD_DOUBLE
                }
                quads.add(RdfQuad(subject, predicate, value, type))
            }

            c == '<' || c == '_' -> add(subject, predicate, iriOrLabel("an object"))
            else -> {
                val word = scanner.word()
                if ((word == "true" || word == "false") && scanner.peek() != ':') {
                    quads.add(RdfQuad(subject, predicate, word, XSD_BOOLEAN))
                } else {
                    add(subject, predicate, prefixedName(word, "an object"))
                }
            }
        }
    }

    private fun literal(subject: String, predicate: String) {
        val value = scanner.string(longQuotes = true)
        scanner.skipBlanks()
        when {
            scanner.peek() == '@' -> quads.add(RdfQuad(subject, predicate, value, XSD_STRING, scanner.languageTag()))
            scanner.peek() == '^' && scanner.peek(1) == '^' -> {
                scanner.advance(2)
                scanner.skipBlanks()
                quads.add(RdfQuad(subject, predicate, value, iri("a datatype")))
            }

            else -> quads.add(RdfQuad(subject, predicate, value, XSD_STRING))
        }
    }

    private fun blankNodeProperties(node: String): Boolean = nested {
        scanner.expect('[')
        scanner.skipBlanks()
        if (skip(']')) return@nested false
        predicatesAndObjects(node)
        scanner.expect(']')
        true
    }

    private fun collection(onHead: (String) -> Unit): String = nested {
        scanner.expect('(')
        scanner.skipBlanks()
        val head = if (scanner.peek() == ')') RDF_NIL else newBlankNode()
        onHead(head)
        var node = head
        while (!skip(')')) {
            obj(node, RDF_FIRST)
            scanner.skipBlanks()
            val rest = if (scanner.peek() == ')') RDF_NIL else newBlankNode()
            add(node, RDF_REST, rest)
            node = rest
        }
        head
    }

    private fun <T> nested(read: () -> T): T {
        if (++depth > MAX_DEPTH) scanner.fail("The document has more than $MAX_DEPTH levels")
        return read().also { depth-- }
    }

    private fun iriOrLabel(expected: String): String {
        if (scanner.peek() != '_') return iri(expected)
        if (scanner.peek(1) != ':') scanner.failAtUnexpected(expected)
        return labels.getOrPut(scanner.blankNodeLabel(), ::newBlankNode)
    }

    private fun iri(expected: String): String =
        if (scanner.peek() == '<') resolve(scanner.iriReference()) else prefixedName(scanner.word(), expected)

    private fun prefixedName(prefix: String, expected: String): String {
        if (scanner.peek() != ':') scanner.failAtUnexpected(expected)
        val namespace = prefixes[prefix] ?: scanner.fail("The prefix '$prefix:' has no definition")
        scanner.advance()
        return namespace + scanner.localName()
    }

    private fun resolve(reference: String): String =
        if (Iri.isAbsolute(reference)) reference else base?.resolve(reference)?.toString() ?: reference

    private fun newBlankNode(): String = "_:b${blankNodes++}"

    private fun add(subject: String, predicate: String, resource: String) {
        quads.add(RdfQuad(subject, predicate, resource))
    }

    private companion object {
        const val MAX_DEPTH = 128
    }
}
