package com.erfangholami.androidsolidservices.host.dispatch

import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver

/**
 * Decoders for the enum values AIDL carries as bare integers.
 *
 * The sharing and notification services are exported and the two sides of the boundary ship
 * independently, so these integers are untrusted: a caller built against a newer SDK can name a
 * mode this build has no entry for, and any app on the device can send an arbitrary one. These
 * throw instead of indexing, which the dispatch helpers turn into an `onError` naming the value.
 */
internal fun requireShareMode(ordinal: Int): ShareMode =
    ShareMode.fromOrdinal(ordinal)
        ?: throw IllegalArgumentException(
            "Unknown ShareMode ordinal $ordinal — this build knows ${ShareMode.entries}",
        )

internal fun requireShareReceiver(kind: Int, value: String?): ShareReceiver =
    ShareReceiver.fromKindOrNull(kind, value)
        ?: throw IllegalArgumentException(
            "Unknown ShareReceiver kind $kind, or a missing identifier for it",
        )

/**
 * This resource with the content type `application/ld+json`, as a client app must get it.
 *
 * A client that was built with version 0.8.x writes each RDF resource as JSON-LD, and never looks at
 * the content type. If the host passed on the `text/turtle` of the server, that client would send
 * JSON-LD under the name of Turtle.
 */
internal fun SolidRDFResource.asJsonLd(): SolidRDFResource =
    SolidRDFResource(getIdentifier(), HTTPAcceptType.JSON_LD, getAllQuads(), getHeaders())

internal fun SolidContainer.asJsonLd(): SolidContainer =
    SolidContainer(getIdentifier(), HTTPAcceptType.JSON_LD, getAllQuads(), getHeaders()).also { it.enrichContained(getContained()) }

internal fun WebId.asJsonLd(): WebId = WebId(getIdentifier(), HTTPAcceptType.JSON_LD, getAllQuads(), getHeaders())
