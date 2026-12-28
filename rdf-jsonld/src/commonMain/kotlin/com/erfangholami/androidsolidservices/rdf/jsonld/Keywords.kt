package com.erfangholami.androidsolidservices.rdf.jsonld

internal const val BASE: String = "@base"
internal const val CONTAINER: String = "@container"
internal const val CONTEXT: String = "@context"
internal const val DIRECTION: String = "@direction"
internal const val GRAPH: String = "@graph"
internal const val ID: String = "@id"
internal const val IMPORT: String = "@import"
internal const val INCLUDED: String = "@included"
internal const val INDEX: String = "@index"
internal const val JSON: String = "@json"
internal const val LANGUAGE: String = "@language"
internal const val LIST: String = "@list"
internal const val NEST: String = "@nest"
internal const val NONE: String = "@none"
internal const val PREFIX: String = "@prefix"
internal const val PROPAGATE: String = "@propagate"
internal const val PROTECTED: String = "@protected"
internal const val REVERSE: String = "@reverse"
internal const val SET: String = "@set"
internal const val TYPE: String = "@type"
internal const val VALUE: String = "@value"
internal const val VERSION: String = "@version"
internal const val VOCAB: String = "@vocab"

internal const val BLANK: String = "_:"

private val KEYWORDS = setOf(
    BASE, CONTAINER, CONTEXT, DIRECTION, GRAPH, ID, IMPORT, INCLUDED, INDEX, JSON, LANGUAGE, LIST, NEST, NONE, PREFIX,
    PROPAGATE, PROTECTED, REVERSE, SET, TYPE, VALUE, VERSION, VOCAB,
    "@default", "@embed", "@explicit", "@omitDefault", "@requireAll",
)

internal fun isKeyword(value: String): Boolean = value in KEYWORDS

internal fun hasKeywordForm(value: String): Boolean =
    value.length > 1 && value[0] == '@' && (1 until value.length).all { value[it] in 'a'..'z' || value[it] in 'A'..'Z' }
