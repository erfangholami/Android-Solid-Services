package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.rdf.Iri

internal fun telemetryOrigin(uri: String): String {
    val iri = Iri.parse(uri)
    val scheme = iri.scheme?.lowercase() ?: "https"
    val host = iri.host?.lowercase() ?: return "$scheme://unknown"
    return iri.port?.let { "$scheme://$host:$it" } ?: "$scheme://$host"
}
