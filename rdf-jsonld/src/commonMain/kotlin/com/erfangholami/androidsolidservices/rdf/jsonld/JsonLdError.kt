package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal enum class JsonLdError(val code: String) {
    COLLIDING_KEYWORDS("colliding keywords"),
    CONFLICTING_INDEXES("conflicting indexes"),
    CONTEXT_OVERFLOW("context overflow"),
    CYCLIC_IRI_MAPPING("cyclic IRI mapping"),
    INVALID_BASE_DIRECTION("invalid base direction"),
    INVALID_BASE_IRI("invalid base IRI"),
    INVALID_CONTAINER_MAPPING("invalid container mapping"),
    INVALID_CONTEXT_ENTRY("invalid context entry"),
    INVALID_CONTEXT_NULLIFICATION("invalid context nullification"),
    INVALID_DEFAULT_LANGUAGE("invalid default language"),
    INVALID_ID_VALUE("invalid @id value"),
    INVALID_IMPORT_VALUE("invalid @import value"),
    INVALID_INCLUDED_VALUE("invalid @included value"),
    INVALID_INDEX_VALUE("invalid @index value"),
    INVALID_IRI_MAPPING("invalid IRI mapping"),
    INVALID_KEYWORD_ALIAS("invalid keyword alias"),
    INVALID_LANGUAGE_MAP_VALUE("invalid language map value"),
    INVALID_LANGUAGE_MAPPING("invalid language mapping"),
    INVALID_LANGUAGE_TAGGED_STRING("invalid language-tagged string"),
    INVALID_LANGUAGE_TAGGED_VALUE("invalid language-tagged value"),
    INVALID_LOCAL_CONTEXT("invalid local context"),
    INVALID_NEST_VALUE("invalid @nest value"),
    INVALID_PREFIX_VALUE("invalid @prefix value"),
    INVALID_PROPAGATE_VALUE("invalid @propagate value"),
    INVALID_PROTECTED_VALUE("invalid @protected value"),
    INVALID_REMOTE_CONTEXT("invalid remote context"),
    INVALID_REVERSE_PROPERTY("invalid reverse property"),
    INVALID_REVERSE_PROPERTY_MAP("invalid reverse property map"),
    INVALID_REVERSE_PROPERTY_VALUE("invalid reverse property value"),
    INVALID_REVERSE_VALUE("invalid @reverse value"),
    INVALID_SCOPED_CONTEXT("invalid scoped context"),
    INVALID_SET_OR_LIST_OBJECT("invalid set or list object"),
    INVALID_TERM_DEFINITION("invalid term definition"),
    INVALID_TYPE_MAPPING("invalid type mapping"),
    INVALID_TYPE_VALUE("invalid type value"),
    INVALID_TYPED_VALUE("invalid typed value"),
    INVALID_VALUE_OBJECT("invalid value object"),
    INVALID_VALUE_OBJECT_VALUE("invalid value object value"),
    INVALID_VERSION_VALUE("invalid @version value"),
    INVALID_VOCAB_MAPPING("invalid vocab mapping"),
    KEYWORD_REDEFINITION("keyword redefinition"),
    LOADING_DOCUMENT_FAILED("loading document failed"),
    PROTECTED_TERM_REDEFINITION("protected term redefinition"),
}

internal class JsonLdException(val error: JsonLdError, detail: String) : RdfSyntaxException("JSON-LD: ${error.code}: $detail")

internal fun fail(error: JsonLdError, detail: String): Nothing = throw JsonLdException(error, detail)

internal fun fail(error: JsonLdError, value: JsonElement): Nothing = fail(
    error,
    when (value) {
        is JsonNull -> "found null"
        is JsonArray -> "found a list"
        is JsonObject -> "found an object"
        is JsonPrimitive -> if (value.isString) "found a text" else "found a number or a boolean"
    },
)
