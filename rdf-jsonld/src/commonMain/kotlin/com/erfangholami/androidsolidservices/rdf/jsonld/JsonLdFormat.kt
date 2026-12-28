package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfReader
import com.erfangholami.androidsolidservices.rdf.RdfWriter

/**
 * JSON-LD 1.1, with the media types `application/ld+json` and `application/json`.
 *
 * The reader has the contexts of Activity Streams 2.0 and of the Solid Notifications Protocol in it.
 * It gets every other context from
 * [RdfReadOptions.documents][com.erfangholami.androidsolidservices.rdf.RdfReadOptions.documents], and
 * it never opens a connection itself. It leaves out a statement with a blank node as its predicate,
 * because RDF does not permit one.
 *
 * The writer uses a prefix only when a reader gets the same IRI back.
 *
 * @param strict `true` to leave out each statement with an IRI that has an illegal character. The
 * default accepts such an IRI, because some servers write one.
 * @param direction the form that a text with a base direction gets in RDF.
 */
public class JsonLdFormat(strict: Boolean = false, direction: JsonLdDirection = JsonLdDirection.I18N_DATATYPE) : RdfFormat {

    private val iris = IriCheck(strict)

    override val mediaTypes: List<String> = listOf("application/ld+json", "application/json")

    override val reader: RdfReader = RdfReader { document, options ->
        val contexts = ContextProcessor(options.documents, MIN_CONTEXT_STEPS + document.length)
        val nodes = Expander(contexts, iris).expand(parseJson(document), options.baseIri)
        QuadBuilder(iris, direction).build(nodes)
    }

    override val writer: RdfWriter = RdfWriter { quads, options -> JsonLdWriter(quads, options.prefixes).write() }

    private companion object {
        const val MIN_CONTEXT_STEPS = 10_000
    }
}

/** The form that a JSON-LD text with an `@direction` gets in RDF, which has no base direction of its own. */
public enum class JsonLdDirection {
    /** The text loses its direction. */
    OMIT,

    /** A literal with a datatype such as `https://www.w3.org/ns/i18n#ar_rtl`. The datatype replaces the language. */
    I18N_DATATYPE,

    /** A blank node with the properties `rdf:value`, `rdf:language` and `rdf:direction`. */
    COMPOUND_LITERAL,
}
