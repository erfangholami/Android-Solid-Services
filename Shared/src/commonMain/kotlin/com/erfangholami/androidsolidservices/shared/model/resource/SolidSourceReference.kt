package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.parcel.CodecParcelable
import com.erfangholami.androidsolidservices.shared.parcel.ParcelCreator
import com.erfangholami.androidsolidservices.shared.parcel.parcelCreator
import com.erfangholami.androidsolidservices.shared.vocab.LDP
import kotlin.jvm.JvmField

/**
 * A lightweight reference to a resource contained inside a [SolidContainer].
 * Populated from the container's RDF dataset, which Solid servers SHOULD enrich
 * with stat metadata per https://solidproject.org/TR/protocol (section on
 * container contained resource metadata).
 *
 * @property identifier  The IRI of the contained resource.
 * @property types       List of `rdf:type` IRI values for the resource.
 * @property size        File size in bytes (`stat:size`), if provided by the server.
 * @property modified    Last-modified datetime string (`dcterms:modified`), if provided.
 * @property mtime       Unix timestamp of last modification (`stat:mtime`), if provided.
 * @property contentType Content-type hint derived from `rdf:type` media-type URI, if present.
 * @property headMetadata Full HTTP HEAD metadata for this resource, populated after a HEAD request.
 */
public data class SolidSourceReference(
    val identifier: String,
    val types: List<String>,
    val size: Long? = null,
    val modified: String? = null,
    val mtime: Long? = null,
    val contentType: String? = null,
    val headMetadata: SolidMetadata? = null,
) : CodecParcelable {

    /**
     * Returns `true` if [types] includes any LDP container type. This is the reliable
     * check, but only works when the container listing enriched this reference with the
     * child's `rdf:type`; use [isContainerByUri] as a fallback when [types] is empty.
     */
    public fun isContainer(): Boolean =
        types.any {
            it == LDP.BASIC_CONTAINER ||
                    it == LDP.CONTAINER ||
                    it == LDP.DIRECT_CONTAINER ||
                    it == LDP.INDIRECT_CONTAINER
        }

    /**
     * Returns `true` if the [identifier] ends with `/`, the Solid convention for a
     * container URI. A cheap heuristic for when [types] is unavailable.
     */
    public fun isContainerByUri(): Boolean = identifier.endsWith("/")

    public companion object {
        @JvmField
        public val CREATOR: ParcelCreator<SolidSourceReference> = parcelCreator()
    }
}
