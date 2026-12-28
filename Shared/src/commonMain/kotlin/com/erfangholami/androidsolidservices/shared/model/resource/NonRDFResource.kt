package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.parcel.ParcelCreator
import com.erfangholami.androidsolidservices.shared.parcel.parcelCreator
import com.erfangholami.androidsolidservices.shared.util.encodeIri
import kotlin.jvm.JvmField

/**
 * A non-RDF source: a "binary" resource handled as an opaque byte stream.
 *
 * Use this for content that is not RDF — images, PDFs, plain text, and so on. Unlike
 * [RDFResource], it carries no triple model; its body is exposed verbatim through
 * [getEntity] and described only by its [getContentType].
 *
 * For resources fetched from a Solid server, prefer the [SolidNonRDFResource] subtype,
 * which also exposes the response [SolidMetadata]. Use this base type for binary content
 * you construct locally before writing it to a pod.
 *
 * The backing stream is consumed when the body is read or the resource is parcelled, so
 * an instance is single-use; close it (or read it) exactly once.
 *
 * Parcelling buffers the entire body as raw bytes, so binary content survives IPC
 * unchanged. Android's binder transaction buffer is roughly 1 MB per process; sending a
 * larger body over AIDL fails with a `TransactionTooLargeException`.
 *
 * See the Solid Protocol (https://solidproject.org/TR/protocol) and LDP
 * (http://www.w3.org/TR/ldp/) for the non-RDF source model.
 */
public open class NonRDFResource : Resource {

    private val identifier: String
    private val contentType: String
    private val headers: SolidHeaders
    private val entity: InputStream

    public companion object {
        @JvmField
        public val CREATOR: ParcelCreator<NonRDFResource> = parcelCreator()
    }

    public constructor(
        identifier: String,
        contentType: String,
        headers: SolidHeaders?,
        entity: InputStream
    ) {
        this.identifier = encodeIri(identifier)
        this.contentType = contentType
        this.headers = headers ?: SolidHeaders.EMPTY
        this.entity = entity
    }

    public constructor(
        identifier: String,
        contentType: String,
        entity: InputStream
    ) : this(identifier, contentType, null, entity)

    override fun getIdentifier(): String {
        return identifier
    }

    override fun getContentType(): String {
        return contentType
    }

    override fun getHeaders(): SolidHeaders {
        return headers
    }

    override fun getEntity(): InputStream {
        return entity
    }

    override fun close() {
        getEntity().close()
    }
}
