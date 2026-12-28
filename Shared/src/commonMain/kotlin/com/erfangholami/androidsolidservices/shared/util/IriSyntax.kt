package com.erfangholami.androidsolidservices.shared.util

import com.erfangholami.androidsolidservices.rdf.Iri

/**
 * The characters that each part of an IRI can have, and the check of a complete IRI.
 *
 * The rules are those of RFC 2396 and RFC 2732. In addition, a visible character outside ASCII is valid
 * in each place where an escape is valid.
 */
internal object IriSyntax {

    /** The characters that need no escape in any part of an IRI, next to letters and digits. */
    const val MARKS: String = "_-!.~'()*"

    /** The characters of a path that need no escape. */
    const val PATH: String = "$MARKS,;:$&+=/@"

    /** The characters of a query or a fragment that need no escape. */
    const val QUERY: String = "$PATH?[]"

    private const val AUTHORITY = "$MARKS$,;:@&=+"
    private const val LAST_ASCII_LIMIT = 0x80
    private const val ESCAPE_LENGTH = 3

    private val IP_LITERAL_AUTHORITY = Regex("""(?:[^@\[\]]*@)?\[[0-9A-Fa-f:.]+(?:%[A-Za-z0-9._~-]+)?](?::[0-9]*)?""")

    private val SEPARATORS =
        setOf(CharCategory.SPACE_SEPARATOR, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)

    /** Returns `true` when [text] is an IRI or a relative reference in which no character needs an escape. */
    fun isValid(text: String): Boolean {
        val iri = Iri.parse(text)
        val query = iri.query
        val fragment = iri.fragment
        return isValidStart(iri) &&
            (query == null || hasOnly(query, QUERY)) &&
            (fragment == null || hasOnly(fragment, QUERY))
    }

    /** Returns `true` when [c] is outside ASCII and is not a space or a control character. */
    fun isVisibleOutsideAscii(c: Char): Boolean =
        c.code > LAST_ASCII_LIMIT && !c.isISOControl() && c.category !in SEPARATORS

    /** Returns `true` when [iri] has a scheme and then a text that is not a path, for example `mailto:` and `urn:`. */
    fun isOpaque(iri: Iri): Boolean = iri.scheme != null && iri.authority == null && !iri.path.startsWith('/')

    private fun isValidStart(iri: Iri): Boolean {
        val authority = iri.authority
        return when {
            isOpaque(iri) -> (iri.path.isNotEmpty() || iri.query != null) && hasOnly(iri.path, QUERY)
            authority == null -> (iri.scheme != null || ':' !in iri.path.substringBefore('/')) && hasOnly(iri.path, PATH)
            authority.isEmpty() -> iri.toString() != "${iri.scheme?.plus(":").orEmpty()}//" && hasOnly(iri.path, PATH)
            else -> isValidAuthority(authority) && hasOnly(iri.path, PATH)
        }
    }

    private fun isValidAuthority(authority: String): Boolean =
        hasOnly(authority, AUTHORITY) || IP_LITERAL_AUTHORITY.matches(authority)

    private fun hasOnly(text: String, allowed: String): Boolean {
        var index = 0
        while (index < text.length) {
            val c = text[index]
            index += when {
                PercentEncoding.isAsciiLetterOrDigit(c) || c in allowed || isVisibleOutsideAscii(c) -> 1
                PercentEncoding.isEscapeAt(text, index) -> ESCAPE_LENGTH
                else -> return false
            }
        }
        return true
    }
}
