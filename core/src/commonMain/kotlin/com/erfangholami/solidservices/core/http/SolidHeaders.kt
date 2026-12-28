package com.erfangholami.solidservices.core.http

import kotlinx.serialization.Serializable

/**
 * The headers of an answer, without the type of an HTTP library.
 *
 * The module `http` makes this from what the HTTP library of the platform gives back. The functions of the
 * package `core.util` (`getETag`, `getWacAllow`, `getAclUri`, …) read from it.
 *
 * The name of a header has no case, as HTTP says.
 */
@Serializable
public class SolidHeaders(
    private val raw: Map<String, List<String>> = emptyMap(),
) {
    private val byLowerName: Map<String, List<String>>
        get() = raw.entries
            .groupBy({ it.key.lowercase() }, { it.value })
            .mapValues { (_, lists) -> lists.flatten() }

    /** The last value for [name] (case-insensitive), or `null` if the header is absent. */
    public operator fun get(name: String): String? = byLowerName[name.lowercase()]?.lastOrNull()

    /** Every value for [name] (case-insensitive), in order; empty when absent. */
    public fun values(name: String): List<String> = byLowerName[name.lowercase()] ?: emptyList()

    /** The underlying multimap (original casing preserved). */
    public fun toMultimap(): Map<String, List<String>> = raw

    public companion object {
        public val EMPTY: SolidHeaders = SolidHeaders()
    }
}
