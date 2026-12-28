package com.erfangholami.solidservices.sharing

import com.erfangholami.solidservices.sharing.model.ParsedShareLink

/**
 * Encodes and parses the share links a profile puts in QR codes and shareable
 * URLs — the app-facing wrapping of a resource URI, distinct from the on-pod
 * access grant. Lets a profile use an address other than SolidShare's
 * `https://solidshare.app/s`.
 *
 * The default is the SolidShare codec carried by [SolidShareProfile].
 */
public interface ShareLinkCodec {
    /**
     * Builds a deep link that opens [resourceUri] in the app, optionally
     * carrying [ownerWebId] so the receiver can identify the sender and
     * [resourceType] — the RDF class IRI of a typed entity share — as a
     * rendering hint for the receiver's confirmation UI.
     */
    public fun deepLink(
        resourceUri: String,
        ownerWebId: String?,
        resourceType: String? = null,
    ): String

    /** Parses a deep link produced by [deepLink], or `null` if it isn't one. */
    public fun parse(deepLink: String): ParsedShareLink?

    /** The bare `https://…` URL form of [resourceUri] for non-app scanners. */
    public fun bareUrl(resourceUri: String): String
}
