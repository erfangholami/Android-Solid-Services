package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

/**
 * One text syntax for RDF, for example Turtle or JSON-LD.
 *
 * This interface is all that the rest of the library knows about RDF syntax. Implement it to add a
 * syntax, or to replace the implementation of one, and put the result in an [RdfFormats].
 *
 * The library calls one instance from many threads at the same time. Thus an implementation must
 * not keep state between calls.
 */
public interface RdfFormat {

    /**
     * The media types that this format answers to, in lower case and without parameters.
     *
     * The first one is the type that the library asks a server for.
     */
    public val mediaTypes: List<String>

    /** Reads this format. It is `null` for a format that the library can only write. */
    public val reader: RdfReader? get() = null

    /** Writes this format. It is `null` for a format that the library can only read. */
    public val writer: RdfWriter? get() = null
}

/** Reads a document in one RDF syntax. */
public fun interface RdfReader {

    /**
     * Returns the statements in [document], in the order of the document.
     *
     * A reader gives each text the datatype `xsd:string`, also a text with a language tag. It does no
     * network access: when it needs another document, it asks [RdfReadOptions.documents] for it.
     *
     * @throws RdfSyntaxException when [document] is not correct in this syntax.
     * @throws RdfDocumentRequiredException when a document that the reader needs is not available.
     */
    public fun read(document: String, options: RdfReadOptions): List<RdfQuad>
}

/** Writes statements in one RDF syntax. */
public fun interface RdfWriter {

    /**
     * Returns the text of a document that contains [quads].
     *
     * A writer must not lose data silently.
     *
     * @throws RdfException when this syntax cannot express one of the [quads], for example a named
     *   graph in Turtle.
     */
    public fun write(quads: List<RdfQuad>, options: RdfWriteOptions): String
}

/**
 * The input for one call of an [RdfReader].
 *
 * @property baseIri the address of the document. The reader resolves relative IRIs against it. With
 *   `null`, a relative IRI has no meaning: a reader keeps it as it is or leaves the statement out.
 * @property documents the other documents that the reader can use, for example JSON-LD contexts.
 */
public class RdfReadOptions(
    public val baseIri: String? = null,
    public val documents: RdfDocumentSource = RdfDocumentSource.None,
)

/**
 * The input for one call of an [RdfWriter].
 *
 * @property prefixes the short names that the writer can use, for example `foaf` to
 *   `http://xmlns.com/foaf/0.1/`. A writer uses only the names that make the document shorter.
 */
public class RdfWriteOptions(
    public val prefixes: Map<String, String> = emptyMap(),
)

/** Gives a reader the text of other documents that it needs. */
public fun interface RdfDocumentSource {

    /** Returns the text of the document at [iri], or `null` when it is not available. */
    public fun find(iri: String): String?

    /** A source without documents. */
    public object None : RdfDocumentSource {
        override fun find(iri: String): String? = null
    }
}
