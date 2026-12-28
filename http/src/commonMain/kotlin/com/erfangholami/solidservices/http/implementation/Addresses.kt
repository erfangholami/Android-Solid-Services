package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.decodeEscapesOrNull
import com.erfangholami.solidservices.core.util.encodeIri
import com.erfangholami.solidservices.core.util.encodeQueryValue
import com.erfangholami.solidservices.rdf.Iri

private val DEFAULT_PORTS = mapOf("http" to ":80", "https" to ":443")

private val ESCAPED_DOT = Regex("%2e", RegexOption.IGNORE_CASE)

private val SEPARATOR = Regex("""/|\\|%(?:25)*(?:2F|5C)""", RegexOption.IGNORE_CASE)

/**
 * Returns [uri] as the address of a request, or a [SolidError.Malformed] failure when it is not an
 * address on the web.
 *
 * The result has an escape for each character that needs one. Its scheme and its host are in lower case.
 * It has a path, and it has no default port, no `.` or `..` segment and no user name or password. Thus each
 * platform sends the same request, and a check of the text is also a check of the place where the request
 * goes.
 */
@InternalSolidApi
public fun addressOf(uri: String): SolidResult<String> {
    val iri = try {
        Iri.parse(encodeIri(uri))
    } catch (e: IllegalArgumentException) {
        return SolidResult.Failure(SolidError.Malformed("The address is not an IRI.", e))
    }
    val scheme = iri.scheme?.lowercase()
    val defaultPort = DEFAULT_PORTS[scheme]
    if (defaultPort == null || iri.host.isNullOrEmpty()) {
        return SolidResult.Failure(SolidError.Malformed("The address is not an http or https address."))
    }
    val server = iri.authority.orEmpty().substringAfterLast('@').lowercase().removeSuffix(defaultPort).removeSuffix(":")
    val address = buildString(uri.length) {
        append(scheme).append("://").append(server).append(withoutDotSegments(iri.path))
        iri.query?.let { append('?').append(it) }
        iri.fragment?.let { append('#').append(it) }
    }
    return SolidResult.Success(address)
}

/**
 * Returns [address] in the form in which the Community Solid Server names its resources. It has an escape for
 * each character that `encodeURIComponent` of JavaScript escapes, for example `,`, `+` and `@`. It has no other
 * escape, no query and no fragment.
 */
internal fun escapedNamesOf(address: String): String {
    val iri = Iri.parse(address)
    var end = 0
    return buildString(address.length) {
        append(iri.origin)
        SEPARATOR.findAll(iri.path).forEach { separator ->
            append(escapedName(iri.path.substring(end, separator.range.first))).append(separator.value.uppercase())
            end = separator.range.last + 1
        }
        append(escapedName(iri.path.substring(end)))
    }
}

private fun escapedName(name: String): String = decodeEscapesOrNull(name)?.let(::encodeQueryValue) ?: name

/** Returns `true` when [url] is an address on the web, without a user name. */
internal fun isWebAddress(url: String): Boolean {
    val iri = Iri.parse(url)
    return iri.scheme in DEFAULT_PORTS && '@' !in iri.authority.orEmpty()
}

private fun withoutDotSegments(path: String): String {
    val segments = path.split('/').drop(1)
    val kept = ArrayList<String>(segments.size)
    segments.forEachIndexed { index, segment ->
        val name = segment.replace(ESCAPED_DOT, ".")
        if (name == "..") kept.removeLastOrNull()
        if (name != "." && name != "..") kept += segment else if (index == segments.lastIndex) kept += ""
    }
    return kept.joinToString("/", prefix = "/")
}
