package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfReader
import com.erfangholami.androidsolidservices.rdf.RdfWriter

/**
 * Turtle, the format that a Solid server uses for most of its data.
 *
 * The reader gives new labels to the blank nodes of a document. The writer writes one group of lines
 * for each subject and puts the prefixes that it uses first.
 *
 * Specification: https://www.w3.org/TR/turtle/
 *
 * @param strict with `true`, the reader refuses an IRI with a character that Turtle does not allow,
 *   for example a space. With `false` it accepts such an IRI, because some servers write them.
 */
public class TurtleFormat(private val strict: Boolean = false) : RdfFormat {

    override val mediaTypes: List<String> = listOf("text/turtle", "application/x-turtle")

    override val reader: RdfReader = RdfReader { document, options -> TurtleReader(document, options.baseIri, strict).read() }

    override val writer: RdfWriter = RdfWriter { quads, options -> TurtleWriter(quads, options.prefixes).write() }
}
