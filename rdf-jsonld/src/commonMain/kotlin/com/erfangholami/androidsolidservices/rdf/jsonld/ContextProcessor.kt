package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfDocumentSource
import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class ContextProcessor(private val documents: RdfDocumentSource, private var remainingSteps: Int) {

    private class Options(
        val baseUrl: String?,
        val remote: List<String>,
        val overrideProtected: Boolean,
        val propagate: Boolean,
        val validateScoped: Boolean,
    )

    private val loaded = HashMap<String, JsonElement>()
    private var depth = 0

    fun process(
        active: ActiveContext,
        local: JsonElement,
        baseUrl: String?,
        remote: List<String> = emptyList(),
        overrideProtected: Boolean = false,
        propagate: Boolean = true,
        validateScoped: Boolean = true,
    ): ActiveContext {
        if (remainingSteps-- <= 0) fail(JsonLdError.CONTEXT_OVERFLOW, "the contexts of this document need too much work")
        if (depth >= MAX_DEPTH) fail(JsonLdError.CONTEXT_OVERFLOW, "the contexts of this document have more than $MAX_DEPTH levels")
        depth++
        val propagated = (local as? JsonObject)?.get(PROPAGATE)?.flag ?: propagate
        var result = active.copy()
        if (!propagated && result.previous == null) result.previous = active
        val options = Options(baseUrl, remote, overrideProtected, propagated, validateScoped)
        for (context in local.items()) result = update(result, context, options)
        depth--
        return result
    }

    private fun update(active: ActiveContext, context: JsonElement, options: Options): ActiveContext {
        val reference = context.text
        return when {
            context is JsonNull -> reset(active, options)
            reference != null -> remote(active, resolve(reference, options.baseUrl), options)
            context is JsonObject -> active.also { define(it, withImport(context, options.baseUrl), options) }
            else -> fail(JsonLdError.INVALID_LOCAL_CONTEXT, context)
        }
    }

    private fun reset(active: ActiveContext, options: Options): ActiveContext {
        if (!options.overrideProtected && active.terms.values.any { it.protected }) {
            fail(JsonLdError.INVALID_CONTEXT_NULLIFICATION, "the context has protected terms")
        }
        return ActiveContext(active.originalBase).apply { if (!options.propagate) previous = active }
    }

    private fun remote(active: ActiveContext, iri: String, options: Options): ActiveContext = when {
        !options.validateScoped && iri in options.remote -> active
        else -> process(
            active, load(iri), iri, options.remote + iri, options.overrideProtected, options.propagate, options.validateScoped,
        )
    }

    private fun define(active: ActiveContext, context: JsonObject, options: Options) {
        context[VERSION]?.let {
            if ((it as? JsonPrimitive)?.takeIf { value -> !value.isString }?.content?.toDoubleOrNull() != SUPPORTED_VERSION) {
                fail(JsonLdError.INVALID_VERSION_VALUE, it)
            }
        }
        if (options.remote.isEmpty()) context[BASE]?.let { active.baseIri = base(active, it) }
        context[VOCAB]?.let { active.vocabulary = vocabulary(active, it) }
        context[LANGUAGE]?.let { active.language = language(it, JsonLdError.INVALID_DEFAULT_LANGUAGE) }
        context[DIRECTION]?.let { active.direction = direction(it) }
        context[PROPAGATE]?.let { it.flag ?: fail(JsonLdError.INVALID_PROPAGATE_VALUE, it) }
        val protected = context[PROTECTED]?.let { it.flag ?: fail(JsonLdError.INVALID_PROTECTED_VALUE, it) } ?: false
        val definer = TermDefiner(this, active, context, options.baseUrl, options.remote, protected, options.overrideProtected)
        for (term in context.keys) if (term !in CONTEXT_KEYWORDS) definer.define(term)
    }

    private fun base(active: ActiveContext, value: JsonElement): Iri? {
        if (value is JsonNull) return null
        val reference = value.text ?: fail(JsonLdError.INVALID_BASE_IRI, value)
        if (Iri.isAbsolute(reference)) return Iri.parse(reference)
        return active.baseIri?.resolve(reference) ?: fail(JsonLdError.INVALID_BASE_IRI, value)
    }

    private fun vocabulary(active: ActiveContext, value: JsonElement): String? {
        if (value is JsonNull) return null
        val reference = value.text ?: fail(JsonLdError.INVALID_VOCAB_MAPPING, value)
        return active.expand(reference, documentRelative = true)
    }

    private fun withImport(context: JsonObject, baseUrl: String?): JsonObject {
        val value = context[IMPORT] ?: return context
        val reference = value.text ?: fail(JsonLdError.INVALID_IMPORT_VALUE, value)
        val imported = load(resolve(reference, baseUrl)) as? JsonObject ?: fail(JsonLdError.INVALID_REMOTE_CONTEXT, value)
        if (IMPORT in imported) fail(JsonLdError.INVALID_CONTEXT_ENTRY, value)
        return JsonObject(imported + context)
    }

    private fun resolve(reference: String, baseUrl: String?): String {
        val iri = (baseUrl?.let { Iri.parse(it).resolve(reference) } ?: Iri.parse(reference)).toString()
        return if (Iri.isAbsolute(iri)) iri else fail(JsonLdError.LOADING_DOCUMENT_FAILED, reference)
    }

    private fun load(iri: String): JsonElement = loaded.getOrPut(iri) {
        val document = documents.find(iri)?.let { text ->
            try {
                parseJson(text)
            } catch (e: RdfSyntaxException) {
                fail(JsonLdError.INVALID_REMOTE_CONTEXT, "$iri: ${e.message}")
            }
        } ?: BundledContexts.find(iri) ?: throw RdfDocumentRequiredException(iri)
        (document as? JsonObject)?.get(CONTEXT) ?: fail(JsonLdError.INVALID_REMOTE_CONTEXT, iri)
    }

    companion object {
        private const val MAX_DEPTH = 16
        private const val SUPPORTED_VERSION = 1.1
        private val CONTEXT_KEYWORDS = setOf(BASE, DIRECTION, IMPORT, LANGUAGE, PROPAGATE, PROTECTED, VERSION, VOCAB)

        fun direction(value: JsonElement): String? {
            if (value is JsonNull) return null
            return value.text?.takeIf { it == "ltr" || it == "rtl" } ?: fail(JsonLdError.INVALID_BASE_DIRECTION, value)
        }

        fun language(value: JsonElement, error: JsonLdError): String? =
            if (value is JsonNull) null else value.text ?: fail(error, value)
    }
}
