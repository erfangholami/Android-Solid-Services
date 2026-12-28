package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.Iri
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

internal class TermDefiner(
    private val processor: ContextProcessor,
    private val active: ActiveContext,
    private val context: JsonObject,
    private val baseUrl: String?,
    private val remote: List<String>,
    private val protected: Boolean,
    private val overrideProtected: Boolean,
) {
    private class Mapping(val iri: String?, val prefix: Boolean = false)

    private val complete = HashMap<String, Boolean>()

    fun require(term: String) {
        if (term in context && complete[term] != true) define(term)
    }

    fun define(term: String) {
        if (complete[term] == true) return
        if (complete[term] == false) fail(JsonLdError.CYCLIC_IRI_MAPPING, term)
        if (term.isEmpty()) fail(JsonLdError.INVALID_TERM_DEFINITION, "a term has no characters")
        complete[term] = false
        create(term, context.getValue(term))
        complete[term] = true
    }

    private fun create(term: String, value: JsonElement) {
        if (term == TYPE) requireTypeContainer(value) else if (isKeyword(term)) fail(JsonLdError.KEYWORD_REDEFINITION, term)
        if (term != TYPE && hasKeywordForm(term)) return
        val previous = active.terms.remove(term)
        val entries = when {
            value is JsonNull || value.text != null -> jsonObjectOf(ID to value)
            else -> value as? JsonObject ?: fail(JsonLdError.INVALID_TERM_DEFINITION, value)
        }
        val definition = definition(term, entries, simple = value.text != null) ?: return
        if (definition.context != null) validate(term, definition.context)
        active.terms[term] = if (overrideProtected || previous?.protected != true) definition else unchanged(term, previous, definition)
    }

    private fun requireTypeContainer(value: JsonElement) {
        val entries = (value as? JsonObject)?.takeIf { it.isNotEmpty() && it.keys.all { key -> key == CONTAINER || key == PROTECTED } }
        if (entries == null || entries[CONTAINER].items().any { it.text != SET }) fail(JsonLdError.KEYWORD_REDEFINITION, TYPE)
    }

    private fun unchanged(term: String, previous: TermDefinition, definition: TermDefinition): TermDefinition {
        if (definition.copy(protected = true, baseUrl = previous.baseUrl) != previous) fail(JsonLdError.PROTECTED_TERM_REDEFINITION, term)
        return previous
    }

    private fun definition(term: String, entries: JsonObject, simple: Boolean): TermDefinition? {
        val start = TermDefinition(
            iri = null,
            protected = entries[PROTECTED]?.let { it.flag ?: fail(JsonLdError.INVALID_PROTECTED_VALUE, it) } ?: protected,
            type = entries[TYPE]?.let(::type),
        )
        if (REVERSE in entries) return reverse(term, entries, start)
        val mapping = mapping(term, entries[ID], simple) ?: return null
        val container = entries[CONTAINER]?.let(::container).orEmpty()
        val definition = start.copy(
            iri = mapping.iri,
            prefix = mapping.prefix,
            container = container,
            type = if (TYPE in container) typeOfTypeMap(term, start.type) else start.type,
            index = entries[INDEX]?.let { index(it, container) },
            context = entries[CONTEXT],
            baseUrl = baseUrl.takeIf { CONTEXT in entries },
            language = entries[LANGUAGE]?.takeIf { TYPE !in entries }
                ?.let { Setting(ContextProcessor.language(it, JsonLdError.INVALID_LANGUAGE_MAPPING)) },
            direction = entries[DIRECTION]?.takeIf { TYPE !in entries }?.let { Setting(ContextProcessor.direction(it)) },
            nest = entries[NEST]?.let(::nest),
        )
        entries.keys.firstOrNull { it !in ENTRIES }?.let { fail(JsonLdError.INVALID_TERM_DEFINITION, "$term has the entry $it") }
        return entries[PREFIX]?.let { definition.copy(prefix = prefix(term, it, mapping.iri)) } ?: definition
    }

    private fun type(value: JsonElement): String {
        val type = value.text?.let(::expand)
        if (type == null || (type !in TYPE_KEYWORDS && !Iri.isAbsolute(type))) fail(JsonLdError.INVALID_TYPE_MAPPING, value)
        return type
    }

    private fun typeOfTypeMap(term: String, type: String?): String = when (type) {
        null -> ID
        ID, VOCAB -> type
        else -> fail(JsonLdError.INVALID_TYPE_MAPPING, term)
    }

    private fun reverse(term: String, entries: JsonObject, start: TermDefinition): TermDefinition? {
        if (ID in entries || NEST in entries) fail(JsonLdError.INVALID_REVERSE_PROPERTY, term)
        val reference = entries.getValue(REVERSE).text ?: fail(JsonLdError.INVALID_IRI_MAPPING, term)
        if (hasKeywordForm(reference)) return null
        val iri = expand(reference)?.takeIf(::isIriOrBlankNode) ?: fail(JsonLdError.INVALID_IRI_MAPPING, reference)
        val container = entries[CONTAINER]?.takeIf { it !is JsonNull }
        if (container != null && container.text != SET && container.text != INDEX) fail(JsonLdError.INVALID_REVERSE_PROPERTY, term)
        return start.copy(iri = iri, reverse = true, container = setOfNotNull(container?.text))
    }

    private fun mapping(term: String, id: JsonElement?, simple: Boolean): Mapping? {
        if (id == null || id.text == term) return Mapping(implicitIri(term))
        if (id is JsonNull) return Mapping(null)
        val reference = id.text ?: fail(JsonLdError.INVALID_IRI_MAPPING, id)
        if (!isKeyword(reference) && hasKeywordForm(reference)) return null
        val iri = expand(reference)?.takeIf { isKeyword(it) || isIriOrBlankNode(it) } ?: fail(JsonLdError.INVALID_IRI_MAPPING, reference)
        if (iri == CONTEXT) fail(JsonLdError.INVALID_KEYWORD_ALIAS, term)
        if (term.indexOf(':', startIndex = 1) in 1 until term.lastIndex || '/' in term) {
            complete[term] = true
            if (expand(term) != iri) fail(JsonLdError.INVALID_IRI_MAPPING, term)
        }
        return Mapping(iri, simple && ':' !in term && '/' !in term && (iri.startsWith(BLANK) || iri.last() in GENERAL_DELIMITERS))
    }

    private fun implicitIri(term: String): String = when {
        term.indexOf(':', startIndex = 1) > 0 -> {
            val prefix = term.substringBefore(':')
            val suffix = term.substringAfter(':')
            if (!suffix.startsWith("//")) require(prefix)
            active.terms[prefix]?.iri?.plus(suffix) ?: term
        }

        '/' in term -> active.expand(term)?.takeIf(Iri::isAbsolute) ?: fail(JsonLdError.INVALID_IRI_MAPPING, term)
        term == TYPE -> TYPE
        else -> active.vocabulary?.plus(term) ?: fail(JsonLdError.INVALID_IRI_MAPPING, term)
    }

    private fun container(value: JsonElement): Set<String> {
        val names = value.items().map { it.text ?: fail(JsonLdError.INVALID_CONTAINER_MAPPING, value) }
        val main = names.toSet() - SET
        val valid = when (main.size) {
            0 -> names.isNotEmpty()
            1 -> main.first() in CONTAINERS && (main.first() != LIST || names.size == 1)
            else -> main == setOf(GRAPH, ID) || main == setOf(GRAPH, INDEX)
        }
        return if (valid) names.toSet() else fail(JsonLdError.INVALID_CONTAINER_MAPPING, value)
    }

    private fun index(value: JsonElement, container: Set<String>): String {
        val index = value.text
        if (index == null || INDEX !in container || expand(index)?.let(Iri::isAbsolute) != true) {
            fail(JsonLdError.INVALID_TERM_DEFINITION, value)
        }
        return index
    }

    private fun validate(term: String, scoped: JsonElement) {
        try {
            processor.process(active, scoped, baseUrl, remote, overrideProtected = true, validateScoped = false)
        } catch (e: JsonLdException) {
            if (e.error == JsonLdError.CONTEXT_OVERFLOW) throw e else fail(JsonLdError.INVALID_SCOPED_CONTEXT, "$term: ${e.message}")
        }
    }

    private fun nest(value: JsonElement): String =
        value.text?.takeIf { it == NEST || !isKeyword(it) } ?: fail(JsonLdError.INVALID_NEST_VALUE, value)

    private fun prefix(term: String, value: JsonElement, iri: String?): Boolean {
        if (':' in term || '/' in term) fail(JsonLdError.INVALID_TERM_DEFINITION, term)
        val prefix = value.flag ?: fail(JsonLdError.INVALID_PREFIX_VALUE, value)
        if (prefix && iri != null && isKeyword(iri)) fail(JsonLdError.INVALID_TERM_DEFINITION, term)
        return prefix
    }

    private fun expand(value: String): String? = active.expand(value, pending = this)

    private fun isIriOrBlankNode(value: String): Boolean = value.startsWith(BLANK) || Iri.isAbsolute(value)

    private companion object {
        const val GENERAL_DELIMITERS = ":/?#[]@"
        val TYPE_KEYWORDS = setOf(ID, JSON, NONE, VOCAB)
        val CONTAINERS = setOf(GRAPH, ID, INDEX, LANGUAGE, LIST, TYPE)
        val ENTRIES = setOf(ID, REVERSE, CONTAINER, CONTEXT, DIRECTION, INDEX, LANGUAGE, NEST, PREFIX, PROTECTED, TYPE)
    }
}
