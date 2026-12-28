package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.Iri

internal class IriCheck(private val strict: Boolean) {

    fun isWellFormed(iri: String): Boolean =
        Iri.isAbsolute(iri) && !(strict && (iri.any { it <= ' ' || it in ILLEGAL } || iri.indexOf('#') != iri.lastIndexOf('#')))

    private companion object {
        const val ILLEGAL = "<>\"{}|\\^`"
    }
}
