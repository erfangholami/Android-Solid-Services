package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.util.IriUtils.canonical
import com.erfangholami.solidservices.rdf.Iri

/**
 * Utilities for working with IRIs (Internationalized Resource Identifiers)
 * in the context of the Solid protocol.
 *
 * These helpers provide basic normalization and validation aligned with the Solid
 * Protocol's IRI requirements. To split an IRI into its parts, use [Iri].
 *
 * Spec: https://solidproject.org/TR/protocol — IRI handling
 */
public object IriUtils {

    private val VALID_SCHEMES = setOf("http", "https")

    /**
     * Returns `true` if [iri] is a syntactically valid absolute IRI with an
     * `http` or `https` scheme (the only schemes used in Solid).
     */
    public fun isValid(iri: String): Boolean {
        if (iri.isBlank()) return false
        return Iri.parse(iri).scheme in VALID_SCHEMES && IriSyntax.isValid(iri)
    }

    /**
     * Returns `true` if [iri] identifies an LDP container (URI ends with `/`).
     * Per the Solid Protocol, the `/` character indicates a hierarchical
     * container relationship.
     */
    public fun isContainer(iri: String): Boolean = iri.endsWith("/")

    /**
     * Appends a trailing slash to [iri] if absent, returning a container IRI.
     */
    public fun toContainerIri(iri: String): String =
        if (iri.endsWith("/")) iri else "$iri/"

    /**
     * Strips the trailing slash from [iri] if present.
     */
    public fun stripTrailingSlash(iri: String): String =
        if (iri.endsWith("/")) iri.dropLast(1) else iri

    /**
     * Returns the parent container IRI of [iri], or `null` if [iri] is the
     * storage root (no parent).
     *
     * Examples:
     * - `https://pod.example/foo/bar/baz`  → `https://pod.example/foo/bar/`
     * - `https://pod.example/foo/bar/`     → `https://pod.example/foo/`
     * - `https://pod.example/`             → `null`
     */
    public fun parentContainer(iri: String): String? {
        val normalized = stripTrailingSlash(iri)
        val lastSlash = normalized.lastIndexOf('/')
        if (lastSlash <= normalized.indexOf("//") + 1) return null
        return normalized.substring(0, lastSlash + 1)
    }

    /**
     * Returns the last path segment of [iri] (the resource name),
     * excluding any trailing slash.
     *
     * Examples:
     * - `https://pod.example/foo/bar.ttl`  → `bar.ttl`
     * - `https://pod.example/foo/bar/`     → `bar`
     */
    public fun resourceName(iri: String): String {
        val normalized = stripTrailingSlash(iri)
        return normalized.substringAfterLast('/')
    }

    /**
     * Returns the IRI of [name] in the container that holds [iri]. The sibling of a container is a
     * container, with or without a `/` at the end of [name].
     *
     * Returns `null` when [iri] has no parent, or when [name] is not one path segment: it is blank, it
     * is `.` or `..`, or it has a `/` in it.
     */
    public fun sibling(iri: String, name: String): String? {
        val segment = stripTrailingSlash(name)
        if (segment.isBlank() || segment.any { it in PATH_SEPARATORS } || hasDotSegment(segment)) return null
        return parentContainer(iri)?.let { parent -> parent + if (isContainer(iri)) toContainerIri(segment) else segment }
    }

    /**
     * Returns `true` when the path of [iri] has a `.` or `..` segment, also an escaped one.
     *
     * A server or an HTTP client removes such a segment, and then the request goes to another resource
     * than the text of [iri] shows.
     */
    @InternalSolidApi
    public fun hasDotSegment(iri: String): Boolean =
        DOT_SEGMENT.containsMatchIn(Iri.parse(iri).path.filterNot { it.isISOControl() })

    /**
     * Returns `true` when [iri] has the address of a document with access rules, an ACL or an ACR.
     *
     * Use this only to refuse such a document. To find the rules of a resource, a client must read the `Link`
     * header of the resource. This function knows the addresses that the usual servers give: `.acl`, `.acr`
     * or `._aux/acl` at the end of the path, and `ext=acl` or `ext=acr` in the query.
     */
    @InternalSolidApi
    public fun isAccessRules(iri: String): Boolean {
        val parts = Iri.parse(iri.filterNot { it.isISOControl() })
        return ACCESS_RULES_PATH.containsMatchIn(withoutAsciiEscapes(parts.path)) ||
            ACCESS_RULES_QUERY.containsMatchIn(withoutAsciiEscapes(parts.query.orEmpty()))
    }

    private fun withoutAsciiEscapes(text: String): String =
        ESCAPED_ASCII.replace(text) { it.groupValues[1].toInt(radix = 16).toChar().toString() }

    /**
     * Resolves [reference] against [base], returning the resolved IRI string.
     * Handles relative references such as `/path/to/resource`, as RFC 3986, section 5.2, describes.
     */
    public fun resolve(base: String, reference: String): String =
        Iri.parse(base).resolve(reference).toString()

    /**
     * Returns the canonical form of [iri] for equivalence comparison:
     * lower-cases the scheme and host, removes `.`/`..` dot-segments and empty segments, and
     * normalizes percent-encoding. **Path case, the trailing slash, an escaped `/`,
     * and any fragment are preserved** — a file `x` and a container `x/`, or
     * two different `#fragment`s, are genuinely distinct resources/agents and
     * must NOT be unified. Returns [iri] itself when it has no scheme and host, or is not valid.
     */
    public fun canonical(iri: String): String {
        val parts = Iri.parse(iri)
        val scheme = parts.scheme
        val authority = parts.authority
        if (scheme == null || authority.isNullOrEmpty() || !IriSyntax.isValid(iri)) return iri
        return buildString(iri.length) {
            append(scheme.lowercase()).append("://").append(canonicalAuthority(authority))
            append(canonicalPath(parts.path))
            parts.query?.let { append('?').append(canonicalText(it, IriSyntax.QUERY)) }
            parts.fragment?.let { append('#').append(canonicalText(it, IriSyntax.QUERY)) }
        }
    }

    private fun canonicalAuthority(authority: String): String {
        val userEnd = authority.lastIndexOf('@') + 1
        val server = authority.substring(userEnd).lowercase()
        val port = server.substringAfterLast(':', missingDelimiterValue = "x")
        val number = port.toIntOrNull()
        val canonicalServer = when {
            number != null -> server.substringBeforeLast(':') + ":$number"
            port.isEmpty() -> server.trimEnd(':')
            else -> server
        }
        return authority.substring(0, userEnd) + canonicalServer
    }

    private fun canonicalPath(path: String): String {
        if (path.isEmpty()) return path
        val segments = path.split('/').map { segment ->
            segment.split(ESCAPED_SLASH).joinToString("%2F") { canonicalText(it, IriSyntax.PATH) }
        }
        val kept = ArrayList<String>(segments.size)
        segments.forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> kept.removeLastOrNull()
                else -> kept.add(segment)
            }
        }
        val isContainer = kept.isNotEmpty() && segments.last() in SEGMENTS_THAT_END_A_CONTAINER
        return kept.joinToString("/", prefix = "/", postfix = if (isContainer) "/" else "")
    }

    private fun canonicalText(text: String, allowed: String): String {
        val decoded = PercentEncoding.decodeOrNull(text) ?: return text
        return PercentEncoding.encode(decoded, keepEscapes = false) { it in allowed || IriSyntax.isVisibleOutsideAscii(it) }
    }

    /**
     * Returns `true` if [a] and [b] denote the same IRI once [canonical]-ized.
     *
     * Use this when comparing WebIDs, agent URIs, or resource URIs that may differ
     * only in scheme/host case, dot-segments, or percent-encoding.
     */
    public fun sameIri(a: String, b: String): Boolean =
        a == b || canonical(a) == canonical(b)

    private const val IRI_FORBIDDEN = "<>\"{}|^`\\"

    private const val PATH_SEPARATORS = "/\\"

    private val ESCAPED_SLASH = Regex("%2[Ff]")

    private val DOT_SEGMENT = Regex("""(?:^|[/\\]|%2F|%5C)(?:\.|%2E){1,2}(?:[/\\]|%2F|%5C|$)""", RegexOption.IGNORE_CASE)

    private val ESCAPED_ASCII = Regex("%([0-7][0-9A-Fa-f])")

    private val ACCESS_RULES_PATH = Regex("""\.(?:_aux/)?ac[lr]$""", RegexOption.IGNORE_CASE)

    private val ACCESS_RULES_QUERY = Regex("""(?:^|[&;])ext=ac[lr](?:[&;]|$)""", RegexOption.IGNORE_CASE)

    private val SEGMENTS_THAT_END_A_CONTAINER = setOf("", ".", "..")

    /**
     * Escapes [iri] for safe emission inside `<...>` angle brackets in
     * N-Triples / Turtle / N3. The IRIREF production forbids
     * control characters (U+0000–U+0020) and `< > " { } | ^ ` \` unescaped; we
     * replace each with a `\\uXXXX` UCHAR so a hostile or merely unusual IRI
     * can't break out of the term and corrupt the serialized document. Returns
     * the input unchanged when it contains none of those characters.
     */
    public fun escapeIri(iri: String): String {
        if (iri.none { it.code <= 0x20 || it in IRI_FORBIDDEN }) return iri
        return buildString(iri.length + 8) {
            iri.forEach { c ->
                if (c.code <= 0x20 || c in IRI_FORBIDDEN) {
                    append("\\u")
                    append(c.code.toString(16).uppercase().padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
    }
}
