package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

/**
 * The RDF formats that are in use, in the order of preference.
 *
 * This is the one place where a media type becomes a reader or a writer. The set does not change
 * after it is made. Use [plus] to make a new set.
 *
 * @param formats the formats. When two of them have a media type in common, the first one gets it.
 */
public class RdfFormats(formats: List<RdfFormat>) {

    public constructor(vararg formats: RdfFormat) : this(formats.toList())

    /** The formats, in the order of preference. */
    public val formats: List<RdfFormat> = formats.toList()

    private val byMediaType: Map<String, RdfFormat> = buildMap {
        formats.forEach { format ->
            format.mediaTypes.map(::normalize).filterNot(::containsKey).forEach { put(it, format) }
        }
    }

    /**
     * The value for the `Accept` header of a request for an RDF document.
     *
     * It has the first media type of each format that the library can read. The first format has the
     * highest quality value.
     */
    public val acceptHeader: String = formats
        .filter { it.reader != null }
        .mapIndexed { index, format ->
            val tenths = (HIGHEST_QUALITY - index).coerceAtLeast(1)
            format.mediaTypes.first() + if (index == 0) "" else ";q=0.$tenths"
        }
        .joinToString()

    /** Returns `true` when a format can read [mediaType]. Parameters such as `charset` do not matter. */
    public fun canRead(mediaType: String): Boolean = byMediaType[normalize(mediaType)]?.reader != null

    /** Returns `true` when a format can write [mediaType]. Parameters such as `charset` do not matter. */
    public fun canWrite(mediaType: String): Boolean = byMediaType[normalize(mediaType)]?.writer != null

    /**
     * Reads [document] with the format for [mediaType].
     *
     * @throws UnsupportedRdfFormatException when no format can read [mediaType].
     * @throws RdfException when the format cannot read [document].
     */
    public fun read(document: String, mediaType: String, options: RdfReadOptions = RdfReadOptions()): List<RdfQuad> {
        val type = normalize(mediaType)
        val reader = byMediaType[type]?.reader ?: throw UnsupportedRdfFormatException(type, "read")
        return reader.read(document, options)
    }

    /**
     * Writes [quads] with the format for [mediaType].
     *
     * @throws UnsupportedRdfFormatException when no format can write [mediaType].
     * @throws RdfException when the format cannot express [quads].
     */
    public fun write(quads: List<RdfQuad>, mediaType: String, options: RdfWriteOptions = RdfWriteOptions()): String {
        val type = normalize(mediaType)
        val writer = byMediaType[type]?.writer ?: throw UnsupportedRdfFormatException(type, "write")
        return writer.write(quads, options)
    }

    /**
     * Returns a set that also has [format].
     *
     * [format] takes the place of each format that has a media type in common with it, and keeps the
     * preference of the first one. When there is no such format, [format] comes last.
     */
    public operator fun plus(format: RdfFormat): RdfFormats {
        val types = format.mediaTypes.map(::normalize).toSet()
        val replaced = formats.filter { existing -> existing.mediaTypes.any { normalize(it) in types } }
        if (replaced.isEmpty()) return RdfFormats(formats + format)
        val position = formats.indexOf(replaced.first())
        return RdfFormats(formats.take(position) + format + formats.drop(position).filterNot { it in replaced })
    }

    private companion object {
        const val HIGHEST_QUALITY = 10

        fun normalize(mediaType: String): String = mediaType.substringBefore(';').trim().lowercase()
    }
}
