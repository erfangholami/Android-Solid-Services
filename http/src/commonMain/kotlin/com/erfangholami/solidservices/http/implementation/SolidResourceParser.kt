package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.http.HTTPHeaderName
import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.ResourceFactory
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.rdf.RdfDocumentSource
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.rdf.RdfReadOptions

internal object SolidResourceParser {

    private val OTHER_RDF_TYPES = setOf(
        HTTPAcceptType.TURTLE,
        HTTPAcceptType.N3,
        HTTPAcceptType.TRIG,
        HTTPAcceptType.RDF_XML,
        HTTPAcceptType.JSON_RDF,
    )

    fun <T : Any> parse(
        response: SolidRawResponse,
        clazz: ResourceClass<T>,
        documents: RdfDocumentSource = RdfDocumentSource.None,
    ): T {
        val contentType = response.headers[HTTPHeaderName.CONTENT_TYPE] ?: HTTPAcceptType.OCTET_STREAM
        return when (val factory = SolidResourceTypes.factoryFor(clazz)) {
            is ResourceFactory.Rdf -> {
                val type = rdfType(contentType)
                factory.create(response.uri, type, rdfQuads(response, type, documents), response.headers)
            }

            is ResourceFactory.File ->
                factory.create(response.uri, contentType, response.bodyBytes.asInputStream(), response.headers)
        }
    }

    private fun rdfType(contentType: String): String =
        if (SolidRdf.formats.canRead(contentType) || mediaType(contentType) in OTHER_RDF_TYPES) contentType else HTTPAcceptType.JSON_LD

    private fun rdfQuads(response: SolidRawResponse, contentType: String, documents: RdfDocumentSource): List<RdfQuad> {
        val acr = if (mediaType(contentType).endsWith("json")) InruptAcrJson.parseOrNull(response.body, response.uri) else null
        return acr ?: SolidRdf.formats.read(response.body, contentType, RdfReadOptions(response.uri, documents))
    }

    private fun mediaType(contentType: String): String = contentType.substringBefore(';').trim().lowercase()
}
