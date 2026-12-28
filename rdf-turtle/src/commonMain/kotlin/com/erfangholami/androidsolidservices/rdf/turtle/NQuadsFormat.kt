package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfReader
import com.erfangholami.androidsolidservices.rdf.RdfWriter

/**
 * N-Quads: N-Triples with an optional graph name at the end of each line.
 *
 * The reader keeps the labels of the blank nodes.
 *
 * Specification: https://www.w3.org/TR/n-quads/
 *
 * @param strict with `true`, the reader follows the specification exactly. With `false` it also
 *   accepts relative IRIs and characters in an IRI that the specification does not allow.
 */
public class NQuadsFormat(private val strict: Boolean = false) : RdfFormat {

    override val mediaTypes: List<String> = listOf("application/n-quads")

    override val reader: RdfReader = RdfReader { document, options ->
        NQuadsReader(document, options.baseIri, graphs = true, strict = strict).read()
    }

    override val writer: RdfWriter = RdfWriter { quads, _ -> NQuadsWriter(quads, graphs = true).write() }
}
