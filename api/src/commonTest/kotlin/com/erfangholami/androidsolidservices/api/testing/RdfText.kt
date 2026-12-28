package com.erfangholami.androidsolidservices.api.testing

import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf

internal fun readNTriples(text: String, base: String): List<RdfQuad> =
    SolidRdf.formats.read(text, HTTPAcceptType.N_TRIPLES, RdfReadOptions(base))
