package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.rdf.RdfWriteOptions
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.parcel.ParcelCreator
import com.erfangholami.androidsolidservices.shared.parcel.parcelCreator
import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf
import com.erfangholami.androidsolidservices.shared.util.encodeIri
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import com.erfangholami.androidsolidservices.shared.vocab.XSD
import kotlin.jvm.JvmField

/**
 * An RDF source: a resource whose representation is a set of RDF triples.
 *
 * The triples are held in memory as a list of [RdfQuad]s. [getEntity] writes them in the syntax of
 * the content type, for example Turtle or JSON-LD. You read and edit individual properties with
 * [findProperty] / [findAllProperties] (and their per-subject variants) and [addQuad] /
 * [addQuadLiteral] / [clearProperties], rather than manipulating raw RDF text.
 *
 * By convention the resource's own primary subject is the document URI with the
 * fragment `#it`; the per-subject query/mutation overloads default to that subject.
 *
 * For resources fetched from a Solid server, prefer the [SolidRDFResource] subtype,
 * which also exposes the response [SolidMetadata]. Use this base type for RDF documents
 * you construct locally.
 *
 * See the Solid Protocol (https://solidproject.org/TR/protocol) and LDP
 * (http://www.w3.org/TR/ldp/) for the RDF source model.
 */
public open class RDFResource : Resource {

    private val identifier: String
    private val headers: SolidHeaders
    private val contentType: String
    protected var quads: MutableList<RdfQuad>
    protected val itselfSubject: String

    internal val ownSubject: String get() = itselfSubject

    public companion object {
        @JvmField
        public val CREATOR: ParcelCreator<RDFResource> = parcelCreator()

        /**
         * Parses a JSON-LD document into a flat list of [RdfQuad]s, with the JSON-LD format of [SolidRdf].
         *
         * The contexts of Activity Streams 2.0 and of the Solid Notifications Protocol are in the
         * library. This function does no network access, thus a document with another remote context is
         * an error. To give the library such a context, call
         * [read][com.erfangholami.androidsolidservices.rdf.RdfFormats.read] on [SolidRdf.formats].
         *
         * @param jsonLdText the text of the document.
         * @param baseUri the address of the document, against which relative IRIs resolve, or `null`.
         * @return the statements, in the order of the document.
         * @throws com.erfangholami.androidsolidservices.rdf.RdfException when the library cannot read the
         *   document.
         */
        public fun parseJsonLd(jsonLdText: String, baseUri: String? = null): MutableList<RdfQuad> =
            SolidRdf.formats.read(jsonLdText, HTTPAcceptType.JSON_LD, RdfReadOptions(baseUri)).toMutableList()
    }

    internal constructor(
        identifier: String,
        contentType: String,
        quads: List<RdfQuad>,
        headers: SolidHeaders,
        itselfSubject: String,
    ) {
        this.identifier = identifier
        this.headers = headers
        this.contentType = contentType
        this.quads = quads.toMutableList()
        this.itselfSubject = itselfSubject
    }

    public constructor(identifier: String) : this(identifier, null as List<RdfQuad>?)

    public constructor(identifier: String, quads: List<RdfQuad>?) :
            this(identifier, quads, null)

    public constructor(identifier: String, quads: List<RdfQuad>?, headers: SolidHeaders?) :
            this(identifier, HTTPAcceptType.JSON_LD, quads, headers)

    public constructor(identifier: String, contentType: String, quads: List<RdfQuad>?) :
            this(identifier, contentType, quads, null)

    public constructor(
        identifier: String,
        contentType: String,
        quads: List<RdfQuad>?,
        headers: SolidHeaders?
    ) {
        this.identifier = encodeIri(identifier)
        this.headers = headers ?: SolidHeaders.EMPTY
        this.contentType = contentType
        this.quads = quads?.toMutableList() ?: mutableListOf()
        this.itselfSubject = "$identifier#it"
    }

    /**
     * Adds a triple whose object is an IRI (or blank node).
     *
     * If the number of existing triples with the same [subject] and [predicate] has
     * reached [maxNumber], those triples are first removed so the new value replaces
     * them; below the limit, the triple is simply appended. With the default
     * [maxNumber] of 1 this gives single-valued "set" semantics.
     *
     * @param maxNumber the maximum number of values to keep for this subject/predicate.
     */
    public fun addQuad(
        subject: String,
        predicate: String,
        obj: String,
        maxNumber: Int = 1
    ) {
        addQuadLiteral(subject, predicate, obj, null, null, maxNumber)
    }

    /**
     * Adds a triple whose object is a literal.
     *
     * Replacement semantics match [addQuad]: when the [maxNumber] limit is reached for
     * this [subject]/[predicate], existing values are removed before the new one is added.
     *
     * @param value the literal lexical value.
     * @param datatype the literal datatype IRI; defaults to `xsd:string`.
     * @param language a language tag for a language-tagged string, or `null`.
     * @param maxNumber the maximum number of values to keep for this subject/predicate.
     */
    public fun addQuadLiteral(
        subject: String,
        predicate: String,
        value: String,
        datatype: String? = XSD.STRING,
        language: String? = null,
        maxNumber: Int = 1
    ) {
        val quad = RdfQuad(subject, predicate, value, datatype, language)
        val current = quads.filter { it.subject == subject && it.predicate == predicate }
        if (current.size < maxNumber) {
            quads.add(quad)
            return
        }
        quads.removeAll { it.subject == subject && it.predicate == predicate }
        quads.add(quad)
    }

    /**
     * Ensures [subject] carries an `rdf:type` triple with [typeIri], preserving any
     * other type triples already present.
     *
     * Unlike `addQuad(subject, RDF.TYPE, typeIri)` — whose default single-value
     * semantics would replace every existing `rdf:type` — this appends only when the
     * type is absent, so types written by other applications survive a parse/serialize
     * round trip.
     */
    public fun ensureType(subject: String, typeIri: String) {
        val present = quads.any {
            it.subject == subject && it.predicate == RDF.TYPE && it.`object` == typeIri
        }
        if (!present) {
            addQuad(subject, RDF.TYPE, typeIri, maxNumber = Int.MAX_VALUE)
        }
    }

    /**
     * Removes every triple with the given [predicate] for [subject].
     *
     * @param subject the subject to clear; defaults to this resource's primary subject.
     */
    public fun clearProperties(predicate: String, subject: String = itselfSubject) {
        quads.removeAll { it.subject == subject && it.predicate == predicate }
    }

    /** Returns the object values of every triple with the given [predicate], across all subjects. */
    public fun findAllProperties(predicate: String): List<String> =
        quads.filter { it.predicate == predicate }.map { it.`object` }

    /** Returns the object value of the first triple with the given [predicate], or `null` if none. */
    public fun findProperty(predicate: String): String? =
        quads.find { it.predicate == predicate }?.`object`

    /** Returns the object values of every triple matching the given [subject] and [predicate]. */
    public fun findAllPropertiesForSubject(subject: String, predicate: String): List<String> =
        quads.filter { it.subject == subject && it.predicate == predicate }.map { it.`object` }

    /** Returns the object value of the first triple matching [subject] and [predicate], or `null`. */
    public fun findPropertyForSubject(subject: String, predicate: String): String? =
        quads.find { it.subject == subject && it.predicate == predicate }?.`object`

    /** Returns a snapshot copy of all triples held by this resource. */
    public fun getAllQuads(): List<RdfQuad> = quads.toList()

    override fun getIdentifier(): String = identifier

    override fun getContentType(): String = contentType

    override fun getHeaders(): SolidHeaders = headers

    /**
     * Returns this resource as text in the syntax of [getContentType].
     *
     * @throws com.erfangholami.androidsolidservices.rdf.RdfException when no format of [SolidRdf] can
     *   write this content type.
     */
    override fun getEntity(): InputStream = serialize(contentType).encodeToByteArray().asInputStream()

    internal fun serialize(mediaType: String): String =
        SolidRdf.formats.write(quads, mediaType, RdfWriteOptions(SolidRdf.prefixes))

    override fun close(): Unit = Unit
}
