package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

private const val ILLEGAL_IN_IRI = "<>\"{}|^`\\"
private const val SPACE = 0x20
private const val DELETE = 0x7F
private const val HEX = 16
private const val ESCAPE_DIGITS = 4

internal fun Char.isIllegalInIri(): Boolean = code <= SPACE || this in ILLEGAL_IN_IRI

internal class TermWriter(quads: List<RdfQuad>) {

    private val labels: Map<String, String>

    init {
        val used = quads.flatMap { quad ->
            if (quad.predicate.startsWith("_:")) throw RdfException("A blank node cannot be a predicate: ${quad.predicate}")
            listOfNotNull(quad.subject, quad.`object`.takeUnless { quad.isLiteralObject }, quad.graph).filter { it.startsWith("_:") }
        }.toSet()
        val (legal, illegal) = used.partition { LEGAL_LABEL.matches(it) }
        var next = 0
        labels = legal.associateWith { it } + illegal.associateWith {
            while ("_:n$next" in used) next++
            "_:n${next++}"
        }
    }

    fun resource(term: String): String = labels[term] ?: iri(term)

    fun iri(value: String): String {
        if (value.none { it.isIllegalInIri() }) return "<$value>"
        return buildString(value.length + ESCAPE_DIGITS) {
            append('<')
            value.forEach { if (it.isIllegalInIri()) appendEscape(it) else append(it) }
            append('>')
        }
    }

    fun literal(quad: RdfQuad, datatype: (String) -> String): String = buildString {
        append('"')
        quad.`object`.forEach { c ->
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (c.code < SPACE || c.code == DELETE) appendEscape(c) else append(c)
            }
        }
        append('"')
        val type = quad.datatype
        val language = quad.language
        when {
            !language.isNullOrEmpty() -> append('@').append(language)
            !type.isNullOrEmpty() && type != XSD_STRING -> append("^^").append(datatype(type))
        }
    }

    private fun StringBuilder.appendEscape(c: Char) {
        append("\\u").append(c.code.toString(HEX).uppercase().padStart(ESCAPE_DIGITS, '0'))
    }

    private companion object {
        val LEGAL_LABEL = Regex("_:[A-Za-z0-9_]([A-Za-z0-9_-]*)")
    }
}
