package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.rdf.Iri

private const val SEGMENT_CHARACTERS =
    PercentEncoding.UNRESERVED_PUNCTUATION + PercentEncoding.SUB_DELIMITERS + ":@"
private const val PATH_CHARACTERS = "$SEGMENT_CHARACTERS/"
private const val QUERY_CHARACTERS = "$PATH_CHARACTERS?"

private val SCHEMES_WITH_A_PATH = setOf("http", "https", "file", "ftp")

/**
 * Returns [iri] with an escape for each character that a request line cannot have.
 *
 * The function escapes blanks, characters outside ASCII and a single `%`. It keeps each valid escape,
 * thus a second call changes nothing, and a `%2F` in a name does not become a separator. An IRI without
 * a path, for example `mailto:jane@example.com`, comes back without a change.
 *
 * @throws IllegalArgumentException when [iri] is not an address, for example a text with blanks and
 *   without a scheme.
 */
public fun encodeIri(iri: String): String {
    val parts = Iri.parse(iri.trim(::isBlankOrControl))
    val isValid = IriSyntax.isValid(iri)
    if (isValid && IriSyntax.isOpaque(parts)) return iri
    val encoded = buildString(iri.length) {
        parts.scheme?.let { append(it).append(':') }
        parts.authority?.let { append("//").append(it) }
        append(encodePart(parts.path, PATH_CHARACTERS))
        parts.query?.let { append('?').append(encodePart(it, QUERY_CHARACTERS)) }
        parts.fragment?.let { append('#').append(encodePart(it, QUERY_CHARACTERS)) }
    }
    require(isValid || parts.scheme?.lowercase() in SCHEMES_WITH_A_PATH && IriSyntax.isValid(encoded)) {
        "The text is not an IRI that the library can encode."
    }
    return encoded
}

/**
 * Returns [text] with an escape for each character that is not a letter, a digit or one of `_-!.~'()*`.
 *
 * The result is safe as the value of a query parameter, because `/`, `?`, `&` and `%` also get an escape.
 */
@InternalSolidApi
public fun encodeQueryValue(text: String): String =
    PercentEncoding.encode(text, keepEscapes = false) { it in IriSyntax.MARKS }

/**
 * Returns [text] with an escape for each character that one segment of a path cannot have.
 *
 * `/`, `?`, `#` and `%` also get an escape, thus the text stays one segment. This is also the form for the
 * text in a `tel:`, `mailto:` or `urn:` IRI.
 */
@InternalSolidApi
public fun encodePathSegment(text: String): String =
    PercentEncoding.encode(text, keepEscapes = false) { it in SEGMENT_CHARACTERS }

/**
 * Replaces each escape in [text] with its character.
 *
 * Returns `null` when [text] has a `%` without two hex digits, or escapes that are not UTF-8.
 */
@InternalSolidApi
public fun decodeEscapesOrNull(text: String): String? = PercentEncoding.decodeOrNull(text)

private fun isBlankOrControl(c: Char): Boolean = c <= ' '

private fun encodePart(text: String, allowed: String): String =
    PercentEncoding.encode(text, keepEscapes = true) { it in allowed }
