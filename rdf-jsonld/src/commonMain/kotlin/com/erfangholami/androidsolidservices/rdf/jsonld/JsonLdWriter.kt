package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.RdfException
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class JsonLdWriter(private val quads: List<RdfQuad>, prefixes: Map<String, String>) {

    private val prefixes = usablePrefixes(prefixes)
    private val usedPrefixes = LinkedHashSet<String>()

    fun write(): String {
        val graphs = quads.distinct().groupBy { it.graph }
        val objects = nodes(graphs[null].orEmpty()) + graphs.filterKeys { it != null }.map { (name, statements) ->
            jsonObjectOf(ID to JsonPrimitive(name), GRAPH to JsonArray(nodes(statements)))
        }
        val content = if (objects.size == 1) objects.single() else jsonObjectOf(GRAPH to JsonArray(objects))
        val context = JsonObject(usedPrefixes.associateWith { JsonPrimitive(prefixes.getValue(it)) })
        return when {
            objects.isEmpty() -> "{}"
            context.isEmpty() -> content.toString()
            else -> JsonObject(mapOf(CONTEXT to context) + content).toString()
        }
    }

    private fun nodes(statements: List<RdfQuad>): List<JsonObject> = statements.groupBy { it.subject }.map { (subject, properties) ->
        val (types, others) = properties.partition { it.predicate == RDF_TYPE && !it.isLiteralObject }
        val node = linkedMapOf<String, JsonElement>(ID to JsonPrimitive(subject))
        if (types.isNotEmpty()) node[TYPE] = oneOrMore(types.map { JsonPrimitive(shortName(it.`object`)) })
        others.groupBy { it.predicate }.forEach { (predicate, values) ->
            if (!Iri.isAbsolute(predicate)) throw RdfException("JSON-LD cannot express the predicate $predicate")
            node[shortName(predicate)] = oneOrMore(values.map(::value))
        }
        JsonObject(node)
    }

    private fun oneOrMore(values: List<JsonElement>): JsonElement = values.singleOrNull() ?: JsonArray(values)

    private fun value(quad: RdfQuad): JsonElement {
        val text = JsonPrimitive(quad.`object`)
        val language = quad.language
        val datatype = quad.datatype
        return when {
            !language.isNullOrEmpty() -> jsonObjectOf(VALUE to text, LANGUAGE to JsonPrimitive(language))
            !quad.isLiteralObject -> jsonObjectOf(ID to text)
            datatype == null || datatype == XSD_STRING -> text
            else -> jsonObjectOf(VALUE to text, TYPE to JsonPrimitive(shortName(datatype)))
        }
    }

    private fun shortName(iri: String): String {
        val prefix = prefixes.entries.firstOrNull { (_, namespace) -> iri.startsWith(namespace) && isSuffix(iri, namespace.length) }
            ?: return iri
        usedPrefixes.add(prefix.key)
        return "${prefix.key}:${iri.substring(prefix.value.length)}"
    }

    private fun isSuffix(iri: String, start: Int): Boolean = start < iri.length && !iri.startsWith("//", start)

    private fun usablePrefixes(prefixes: Map<String, String>): Map<String, String> {
        val schemes = quads.flatMapTo(HashSet()) { quad ->
            listOfNotNull(quad.subject, quad.predicate, quad.`object`.takeUnless { quad.isLiteralObject }, quad.datatype, quad.graph)
                .map { it.substringBefore(':') }
        }
        return prefixes.filter { (name, namespace) ->
            LEGAL_PREFIX.matches(name) && name !in schemes && Iri.isAbsolute(namespace) && namespace.last() in "/#:?"
        }
    }

    private companion object {
        const val RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type"
        const val XSD_STRING = "http://www.w3.org/2001/XMLSchema#string"
        val LEGAL_PREFIX = Regex("[A-Za-z][A-Za-z0-9_-]*")
    }
}
