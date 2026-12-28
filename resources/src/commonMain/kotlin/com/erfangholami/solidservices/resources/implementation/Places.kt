package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.http.implementation.addressOf

/** Returns `true` when a request for [a] and a request for [b] reach the same resource. */
internal fun isSamePlace(a: String, b: String): Boolean {
    val place = placeOf(a)
    return place != null && place == placeOf(b)
}

/**
 * Returns the path of [uri] below [containerUri], or `null` when [uri] is not inside this container.
 *
 * The server writes the list of a container. A foreign server can name each address in it, also one on
 * the pod of the user. Thus each function that goes along a list in the name of the user needs this check.
 */
@InternalSolidApi
public fun pathInside(containerUri: String, uri: String): String? {
    val container = placeOf(IriUtils.toContainerIri(containerUri)) ?: return null
    val place = placeOf(uri) ?: return null
    return if (place.startsWith(container)) place.removePrefix(container).ifEmpty { null } else null
}

/**
 * Returns [uri] as far as a server looks at it: without the fragment, and without the scheme, because a
 * server usually sends a client from `http` to `https`.
 */
private fun placeOf(uri: String): String? =
    addressOf(uri).getOrNull()?.let { IriUtils.canonical(it).substringAfter("://").substringBefore('#') }
