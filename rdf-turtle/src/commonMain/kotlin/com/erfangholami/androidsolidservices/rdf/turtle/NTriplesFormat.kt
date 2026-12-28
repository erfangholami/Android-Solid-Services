package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfReader
import com.erfangholami.androidsolidservices.rdf.RdfWriter

/**
 * N-Triples: one statement on each line, with full IRIs.
 *
 * The reader keeps the labels of the blank nodes.
 *
 * Specification: https://www.w3.org/TR/n-triples/
 *
 * @param strict with `true`, the reader follows the specification exactly. With `false` it also
 *   accepts relative IRIs and characters in an IRI that the specification does not allow.
 */
public class NTriplesFormat(private val strict: Boolean = false) : RdfFormat {

    override val mediaTypes: List<String> = listOf("application/n-triples")

    override val reader: RdfReader = RdfReader { document, options ->
        NQuadsReader(document, options.baseIri, graphs = false, strict = strict).read()
    }

    override val writer: RdfWriter = RdfWriter { quads, _ -> NQuadsWriter(quads, graphs = false).write() }
}
