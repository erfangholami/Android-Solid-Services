package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.Iri
import kotlinx.serialization.json.JsonElement

internal data class Setting(val value: String?)

internal data class TermDefinition(
    val iri: String?,
    val prefix: Boolean = false,
    val protected: Boolean = false,
    val reverse: Boolean = false,
    val type: String? = null,
    val container: Set<String> = emptySet(),
    val language: Setting? = null,
    val direction: Setting? = null,
    val index: String? = null,
    val nest: String? = null,
    val context: JsonElement? = null,
    val baseUrl: String? = null,
)

internal class ActiveContext(val originalBase: String?) {

    var baseIri: Iri? = originalBase?.let(Iri::parse)
    var vocabulary: String? = null
    var language: String? = null
    var direction: String? = null
    var previous: ActiveContext? = null
    val terms: MutableMap<String, TermDefinition> = HashMap()

    fun copy(): ActiveContext {
        val source = this
        return ActiveContext(originalBase).apply {
            baseIri = source.baseIri
            vocabulary = source.vocabulary
            language = source.language
            direction = source.direction
            previous = source.previous
            terms.putAll(source.terms)
        }
    }

    fun scope(term: String?): TermDefinition? = term?.let(terms::get)?.takeIf { it.context != null }

    fun languageOf(term: String?): String? = term?.let(terms::get)?.language.orDefault(language)

    fun directionOf(term: String?): String? = term?.let(terms::get)?.direction.orDefault(direction)

    private fun Setting?.orDefault(default: String?): String? = if (this == null) default else value

    fun expand(
        value: String,
        documentRelative: Boolean = false,
        vocab: Boolean = true,
        pending: TermDefiner? = null,
    ): String? {
        if (isKeyword(value)) return value
        if (hasKeywordForm(value)) return null
        pending?.require(value)
        val definition = terms[value]
        if (definition != null && (vocab || definition.iri?.let(::isKeyword) == true)) return definition.iri
        return expandCompact(value, pending)
            ?: vocabulary?.takeIf { vocab }?.plus(value)
            ?: if (documentRelative) baseIri?.resolve(value)?.toString() ?: value else value
    }

    private fun expandCompact(value: String, pending: TermDefiner?): String? {
        val colon = value.indexOf(':', startIndex = 1)
        if (colon < 0) return null
        val prefix = value.substring(0, value.indexOf(':'))
        val suffix = value.substring(prefix.length + 1)
        if (prefix == "_" || suffix.startsWith("//")) return value
        pending?.require(prefix)
        val definition = terms[prefix]
        if (definition?.iri != null && definition.prefix) return definition.iri + suffix
        return value.takeIf(Iri::isAbsolute)
    }
}
