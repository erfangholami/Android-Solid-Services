package com.erfangholami.androidsolidservices.shared.model.resource

import kotlinx.serialization.Serializable

/**
 * One RDF statement: a triple, and the named graph that it is in, if any.
 *
 * The object of a statement has one of three forms:
 * - An IRI or a blank node: [datatype] and [language] are both `null`.
 * - A typed literal: [datatype] is set and [language] is `null`. A plain text has the type `xsd:string`.
 * - A text with a language tag: [language] is set. A reader also sets [datatype] to `xsd:string`. A
 *   writer uses only the [language].
 *
 * The text of a blank node starts with `_:`. Its label has a meaning only in one document.
 */
@Serializable
public data class RdfQuad(
    val subject: String,
    val predicate: String,
    val `object`: String,
    val datatype: String? = null,
    val language: String? = null,
    val graph: String? = null
) {
    /** `true` when [object] is a literal, i.e. a [datatype] or [language] is set. */
    val isLiteralObject: Boolean get() = datatype != null || language != null

    /** `true` when [subject] is a blank node (has the `_:` prefix). */
    val isBlankSubject: Boolean get() = subject.startsWith("_:")

    /** `true` when [object] is a blank node (not a literal and has the `_:` prefix). */
    val isBlankObject: Boolean get() = !isLiteralObject && `object`.startsWith("_:")
}
