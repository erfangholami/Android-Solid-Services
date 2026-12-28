package com.erfangholami.androidsolidservices.rdf

/**
 * An IRI or a relative reference, split into its five parts.
 *
 * The parts follow RFC 3986, section 3. This class does not check the characters and does not
 * change them. Thus [toString] always gives back the text that [parse] got.
 *
 * @property scheme the part before the first `:`, or `null` for a relative reference.
 * @property authority the part after `//`, or `null` when there is none.
 * @property path the path. It can be empty.
 * @property query the part after `?`, or `null` when there is none.
 * @property fragment the part after `#`, or `null` when there is none.
 */
public class Iri private constructor(
    public val scheme: String?,
    public val authority: String?,
    public val path: String,
    public val query: String?,
    public val fragment: String?,
) {
    /** `true` when this IRI has a scheme. Only such an IRI can be the base for [resolve]. */
    public val isAbsolute: Boolean get() = scheme != null

    /** The host in [authority], without user information and port, or `null` when there is none. */
    public val host: String?
        get() {
            val server = authority?.substringAfterLast('@') ?: return null
            val name = if (server.startsWith('[')) server.substringBefore(']') + "]" else server.substringBefore(':')
            return name.ifEmpty { null }
        }

    /** The port in [authority], or `null` when there is none. */
    public val port: Int?
        get() = authority?.substringAfterLast('@')?.substringAfterLast(']')
            ?.substringAfter(':', missingDelimiterValue = "")?.toIntOrNull()

    /** The scheme and the authority, for example `https://alice.example`, or `null` without both. */
    public val origin: String?
        get() = if (scheme == null || authority == null) null else "$scheme://$authority"

    /** Returns this IRI without its fragment. */
    public fun withoutFragment(): Iri = if (fragment == null) this else Iri(scheme, authority, path, query, null)

    /**
     * Resolves [reference] against this IRI, as RFC 3986, section 5.2, describes.
     *
     * An absolute [reference] comes back without a change. When this IRI is itself relative, there is
     * no base to resolve against and [reference] also comes back without a change.
     */
    public fun resolve(reference: String): Iri {
        val target = parse(reference)
        if (target.isAbsolute || !isAbsolute) return target
        return when {
            target.authority != null ->
                Iri(scheme, target.authority, removeDotSegments(target.path), target.query, target.fragment)

            target.path.isEmpty() -> Iri(scheme, authority, path, target.query ?: query, target.fragment)

            target.path.startsWith('/') ->
                Iri(scheme, authority, removeDotSegments(target.path), target.query, target.fragment)

            else -> Iri(scheme, authority, removeDotSegments(merge(target.path)), target.query, target.fragment)
        }
    }

    private fun merge(relativePath: String): String = when {
        authority != null && path.isEmpty() -> "/$relativePath"
        else -> path.substring(0, path.lastIndexOf('/') + 1) + relativePath
    }

    override fun toString(): String = buildString {
        scheme?.let { append(it).append(':') }
        authority?.let { append("//").append(it) }
        append(path)
        query?.let { append('?').append(it) }
        fragment?.let { append('#').append(it) }
    }

    override fun equals(other: Any?): Boolean = other is Iri && other.toString() == toString()

    override fun hashCode(): Int = toString().hashCode()

    public companion object {

        /** Splits [text] into its parts. Every text has a result, because this function checks no characters. */
        public fun parse(text: String): Iri {
            val schemeEnd = schemeEnd(text)
            var position = if (schemeEnd < 0) 0 else schemeEnd + 1
            var authority: String? = null
            if (text.startsWith("//", position)) {
                val end = text.indexOfFirst(position + 2) { it == '/' || it == '?' || it == '#' }
                authority = text.substring(position + 2, end)
                position = end
            }
            val pathEnd = text.indexOfFirst(position) { it == '?' || it == '#' }
            val path = text.substring(position, pathEnd)
            var query: String? = null
            position = pathEnd
            if (position < text.length && text[position] == '?') {
                val end = text.indexOfFirst(position) { it == '#' }
                query = text.substring(position + 1, end)
                position = end
            }
            val fragment = if (position < text.length) text.substring(position + 1) else null
            return Iri(if (schemeEnd < 0) null else text.substring(0, schemeEnd), authority, path, query, fragment)
        }

        /** Returns `true` when [text] starts with a scheme, for example `https:` or `urn:`. */
        public fun isAbsolute(text: String): Boolean = schemeEnd(text) > 0

        private fun schemeEnd(text: String): Int {
            if (text.isEmpty() || !text[0].isAsciiLetter()) return -1
            for (index in 1 until text.length) {
                val c = text[index]
                if (c == ':') return index
                if (!c.isAsciiLetter() && c !in '0'..'9' && c !in "+-.") return -1
            }
            return -1
        }

        private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

        private inline fun String.indexOfFirst(from: Int, matches: (Char) -> Boolean): Int {
            for (index in from until length) if (matches(this[index])) return index
            return length
        }

        private fun removeDotSegments(path: String): String {
            if ("/." !in path && !path.startsWith('.')) return path
            val rooted = path.startsWith('/')
            val segments = path.removePrefix("/").split('/')
            val kept = ArrayList<String>(segments.size)
            segments.forEachIndexed { index, segment ->
                val last = index == segments.lastIndex
                when (segment) {
                    "." -> if (last) kept.add("")
                    ".." -> {
                        kept.removeLastOrNull()
                        if (last) kept.add("")
                    }

                    else -> kept.add(segment)
                }
            }
            return kept.joinToString("/", prefix = if (rooted) "/" else "")
        }
    }
}
