package com.erfangholami.solidservices.sharing.model

import com.erfangholami.solidservices.core.parcel.CommonParcelable
import com.erfangholami.solidservices.core.parcel.CommonParcelize

/**
 * The decoded contents of a share deep link, for example `https://solidshare.app/s?resource=…`.
 *
 * A link always carries the [resourceUri] it points at, and
 * optionally the [ownerWebId] of the sender so the receiver knows who shared
 * it even on the QR / link path (the notification path already carries the
 * owner). [ownerWebId] is null when the link does not encode a sender.
 *
 * [resourceType] is the RDF class IRI of the entity the link points at (e.g.
 * `https://schema.org/Ticket`) when the sender encoded one — a rendering hint
 * for the receiver's confirmation UI, not a trusted fact. Links never encode
 * the entity's title. Null on untyped links and on the links of older versions.
 */
@CommonParcelize
public data class ParsedShareLink(
    val resourceUri: String,
    val ownerWebId: String?,
    val resourceType: String? = null,
) : CommonParcelable
