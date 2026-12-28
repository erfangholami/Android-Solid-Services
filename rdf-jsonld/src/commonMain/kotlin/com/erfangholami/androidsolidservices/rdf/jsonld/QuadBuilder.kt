package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class QuadBuilder(private val iris: IriCheck, private val direction: JsonLdDirection) {

    private class Value(val text: String, val datatype: String? = null, val language: String? = null, val isLiteral: Boolean = true)

    private val quads = LinkedHashSet<RdfQuad>()
    private val labels = HashMap<String, String>()
    private val indexes = HashMap<Pair<String?, String>, JsonElement>()
    private var blankNodes = 0

    fun build(nodes: List<JsonElement>): List<RdfQuad> {
        nodes.forEach { describe(it as JsonObject, identify(it), null) }
        return quads.toList()
    }

    private fun identify(node: JsonObject): String =
        if (ID in node) relabel(node.getValue(ID).text.orEmpty()) else newBlankNode()

    private fun relabel(term: String): String = if (term.startsWith(BLANK)) labels.getOrPut(term, ::newBlankNode) else term

    private fun newBlankNode(): String = "${BLANK}b${blankNodes++}"

    private fun describe(node: JsonObject, id: String, graph: String?) {
        node[INDEX]?.let { index ->
            if (indexes.getOrPut(graph to id) { index } != index) fail(JsonLdError.CONFLICTING_INDEXES, "a node has two indexes")
        }
        node[TYPE].items().forEach { type ->
            type.text?.let(::relabel)?.let { add(id, RDF_TYPE, Value(it, isLiteral = false), graph) }
        }
        node.forEach { (property, values) ->
            when {
                property == GRAPH -> values.items().forEach { if (isNode(it)) describe(it as JsonObject, identify(it), id) }
                property == INCLUDED -> values.items().forEach { describe(it as JsonObject, identify(it), graph) }
                property == REVERSE -> (values as JsonObject).forEach { (name, subjects) -> addReversed(name, subjects, id, graph) }
                !isKeyword(property) -> values.items().forEach { addObject(id, property, it as JsonObject, graph) }
            }
        }
    }

    private fun addReversed(property: String, subjects: JsonElement, id: String, graph: String?) {
        subjects.items().forEach { subject ->
            val name = identify(subject as JsonObject)
            add(name, property, Value(id, isLiteral = false), graph)
            describe(subject, name, graph)
        }
    }

    private fun addObject(subject: String, property: String, item: JsonObject, graph: String?) {
        val list = item[LIST]
        when {
            VALUE in item -> addLiteral(subject, property, item, graph)
            list != null -> addList(subject, property, list.items(), graph)
            else -> {
                val id = identify(item)
                add(subject, property, Value(id, isLiteral = false), graph)
                describe(item, id, graph)
            }
        }
    }

    private fun addList(subject: String, property: String, items: List<JsonElement>, graph: String?) {
        var head = subject
        var link = property
        items.forEach { item ->
            val node = newBlankNode()
            add(head, link, Value(node, isLiteral = false), graph)
            addObject(node, RDF_FIRST, item as JsonObject, graph)
            head = node
            link = RDF_REST
        }
        add(head, link, Value(RDF_NIL, isLiteral = false), graph)
    }

    private fun addLiteral(subject: String, property: String, item: JsonObject, graph: String?) {
        val language = item[LANGUAGE]?.text
        val type = item[TYPE]?.text
        if (language != null && !LANGUAGE_TAG.matches(language)) return
        if (type != null && type != JSON && !iris.isWellFormed(type)) return
        val literal = literal(item.getValue(VALUE), type, language)
        val base = item[DIRECTION]?.text
        when {
            base == null || direction == JsonLdDirection.OMIT -> add(subject, property, literal, graph)
            direction == JsonLdDirection.I18N_DATATYPE ->
                add(subject, property, Value(literal.text, "$I18N${language.orEmpty().lowercase()}_$base"), graph)

            else -> {
                val node = newBlankNode()
                add(subject, property, Value(node, isLiteral = false), graph)
                add(node, RDF + "value", Value(literal.text, XSD_STRING), graph)
                if (language != null) add(node, RDF + "language", Value(language.lowercase(), XSD_STRING), graph)
                add(node, RDF + "direction", Value(base, XSD_STRING), graph)
            }
        }
    }

    private fun literal(value: JsonElement, type: String?, language: String?): Value {
        val number = (value as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull && it.flag == null }?.let { Decimal.parse(it.content) }
        return when {
            type == JSON -> Value(JsonCanonicalizer.write(value), RDF + "JSON")
            value.flag != null -> Value((value as JsonPrimitive).content, type ?: "${XSD}boolean")
            number == null -> Value(value.text.orEmpty(), type ?: XSD_STRING, language)
            type == XSD_DOUBLE || !number.isShortInteger -> Value(number.toDoubleText(), type ?: XSD_DOUBLE)
            else -> Value(number.toIntegerText(), type ?: "${XSD}integer")
        }
    }

    private fun add(subject: String, predicate: String, value: Value, graph: String?) {
        val isWellFormed = isResource(subject) && iris.isWellFormed(predicate) &&
            (value.isLiteral || isResource(value.text)) && (graph == null || isResource(graph))
        if (isWellFormed) quads.add(RdfQuad(subject, predicate, value.text, value.datatype, value.language, graph))
    }

    private fun isResource(term: String): Boolean = term.startsWith(BLANK) || iris.isWellFormed(term)

    private companion object {
        const val RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        const val XSD = "http://www.w3.org/2001/XMLSchema#"
        const val I18N = "https://www.w3.org/ns/i18n#"
        const val RDF_TYPE = "${RDF}type"
        const val RDF_FIRST = "${RDF}first"
        const val RDF_REST = "${RDF}rest"
        const val RDF_NIL = "${RDF}nil"
        const val XSD_DOUBLE = "${XSD}double"
        const val XSD_STRING = "${XSD}string"
        val LANGUAGE_TAG = Regex("[a-zA-Z]{1,8}(-[a-zA-Z0-9]{1,8})*")
    }
}
