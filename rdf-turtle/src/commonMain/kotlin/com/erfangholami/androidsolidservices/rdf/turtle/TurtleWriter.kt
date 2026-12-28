package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

internal class TurtleWriter(private val quads: List<RdfQuad>, prefixes: Map<String, String>) {

    private val terms = TermWriter(quads)
    private val prefixes = prefixes.filter { (name, namespace) -> LEGAL_PREFIX.matches(name) && namespace.isNotEmpty() }
    private val usedPrefixes = LinkedHashSet<String>()

    fun write(): String {
        if (quads.any { it.graph != null }) throw RdfException("Turtle cannot express a named graph")
        val body = StringBuilder()
        quads.distinct().groupBy { it.subject }.forEach { (subject, statements) ->
            if (body.isNotEmpty()) body.append('\n')
            body.append(shortName(subject))
            val byPredicate = statements.groupBy { it.predicate }.entries.sortedBy { it.key != RDF_TYPE }
            byPredicate.forEachIndexed { index, (predicate, values) ->
                body.append(if (index == 0) " " else " ;\n    ")
                body.append(if (predicate == RDF_TYPE) "a" else shortName(predicate)).append(' ')
                values.joinTo(body) { value(it) }
            }
            body.append(" .\n")
        }
        val header = usedPrefixes.joinToString("") { "@prefix $it: ${terms.iri(prefixes.getValue(it))} .\n" }
        return if (header.isEmpty() || body.isEmpty()) "$header$body" else "$header\n$body"
    }

    private fun value(quad: RdfQuad): String {
        if (!quad.isLiteralObject) return shortName(quad.`object`)
        val shorthand = if (quad.language.isNullOrEmpty()) SHORTHANDS[quad.datatype] else null
        return if (shorthand != null && shorthand.matches(quad.`object`)) quad.`object` else terms.literal(quad, ::shortName)
    }

    private fun shortName(term: String): String {
        if (!term.startsWith("_:")) {
            val name = prefixes.entries.firstOrNull { (_, namespace) ->
                term.startsWith(namespace) && LEGAL_LOCAL_NAME.matches(term.substring(namespace.length))
            }
            if (name != null) {
                usedPrefixes.add(name.key)
                return "${name.key}:${term.substring(name.value.length)}"
            }
        }
        return terms.resource(term)
    }

    private companion object {
        val LEGAL_PREFIX = Regex("[A-Za-z][A-Za-z0-9_-]*")
        val LEGAL_LOCAL_NAME = Regex("[A-Za-z0-9_][A-Za-z0-9_-]*")
        val SHORTHANDS = mapOf(
            XSD_BOOLEAN to Regex("true|false"),
            XSD_INTEGER to Regex("[+-]?[0-9]+"),
            XSD_DECIMAL to Regex("[+-]?[0-9]*\\.[0-9]+"),
            XSD_DOUBLE to Regex("[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)[eE][+-]?[0-9]+"),
        )
    }
}
