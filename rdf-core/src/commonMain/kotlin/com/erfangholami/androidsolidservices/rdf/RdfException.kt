package com.erfangholami.androidsolidservices.rdf

/**
 * The library cannot read or write an RDF document.
 *
 * The message says what is wrong and where, but it never shows the data in the document. An app can
 * send the exceptions of the library to a crash report, and the data belongs to the user.
 */
public open class RdfException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * The text of a document is not correct in its syntax.
 *
 * @property line the line of the mistake, from 1, or `null` when the reader does not know it.
 * @property column the column of the mistake, from 1, or `null` when the reader does not know it.
 */
public open class RdfSyntaxException(
    message: String,
    public val line: Int? = null,
    public val column: Int? = null,
    cause: Throwable? = null,
) : RdfException(if (line == null) message else "$message (line $line, column $column)", cause)

/**
 * No [RdfFormat] can read or write a media type.
 *
 * @property mediaType the media type, in lower case and without parameters.
 */
public class UnsupportedRdfFormatException(
    public val mediaType: String,
    action: String,
) : RdfException("No RDF format is installed that can $action '$mediaType'.")

/**
 * A reader needs another document to understand this one, for example a JSON-LD context.
 *
 * The caller can load the document at [iri], add it to [RdfReadOptions.documents] and read again.
 *
 * @property iri the address of the document that is not available.
 */
public class RdfDocumentRequiredException(
    public val iri: String,
) : RdfException("The document needs '$iri', which is not available.")
