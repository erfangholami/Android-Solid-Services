package com.erfangholami.androidsolidservices.shared.util

import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The current instant as an ISO-8601 UTC string truncated to seconds — the form every
 * `dcterms:created` / `dcterms:modified` and `as:published` literal this library writes takes,
 * so timestamps compare as strings and round-trip through RDF unchanged.
 */
public fun nowIsoDateTime(): String =
    Instant.fromEpochSeconds(Clock.System.now().epochSeconds).toString()
