package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.rdf.RdfReadOptions

fun readNTriples(text: String, base: String): List<RdfQuad> =
    SolidRdf.formats.read(text, HTTPAcceptType.N_TRIPLES, RdfReadOptions(base))
